package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import app.organicmaps.R
import app.organicmaps.sdk.routing.RouteMarkData
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSwap
import fr.hexoria.volt.ev.charge.ChargeSwapFinder
import java.util.concurrent.Executors

/**
 * While driving, the next charging stop is now reported out of service: « La remplacer ? », with the best compatible
 * charger near it, or a word once when there is none. The report may be wrong: the route never changes without a yes.
 */
internal object VoltNextStopStatus {
    /** What a search works on, read on the main thread. [planned] and [between] are counted from the car. */
    private class Job(
        val trip: VoltSpareCharge.Trip,
        val planned: List<ChargeStop>,
        val between: ClosedFloatingPointRange<Double>,
        val finder: ChargeSwapFinder,
        val excluded: Set<String>,
    )

    private class Found(val swap: ChargeSwap, val remainingKm: Double)

    private const val TAG = "VoltNextStop"
    private const val QUESTION_ID = "replace-charge"
    private const val SEARCH_AGAIN_MS = 180_000L
    private const val MAX_ACCESS_CHECKS = 3

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** The chargers along a route, replaced by the tests. */
    internal var stationsAlong: (RouteCorridor) -> List<StationOnRoute> = VoltRouteCharging::stationsAlong

    /** Told without an alternative, and kept by the driver: each once on a trip. */
    private val told = mutableSetOf<String>()
    private val kept = mutableSetOf<String>()
    private val failed = mutableSetOf<String>()

    private var generation = 0
    internal var searching = false
        private set
    private var searched: Pair<String, Long>? = null
    private var found: Found? = null

    /**
     * @param stationId the next charger of the route, null without one ahead or at a charger.
     * @param trip null when the levels ahead are not known. Called as often as wanted.
     */
    @MainThread
    fun check(context: Context, stationId: String?, trip: VoltSpareCharge.Trip?, now: Long) {
        if (stationId == null) return withdraw()
        VoltChargeAvailability.keepFresh(context) {}
        if (stationId in kept || !VoltChargeAvailability.anyBroken(listOf(stationId))) return withdraw()
        val shown = found?.takeIf { trip != null && it.swap.brokenId == stationId }
            ?.let { it.swap.after(it.remainingKm - trip!!.destination.remainingKm) }
        if (shown != null) ask(context, shown) else withdraw()
        val due = searched?.let { (id, at) -> id != stationId || now - at > SEARCH_AGAIN_MS } ?: true
        if (!due || searching) return
        val job = trip?.let { job(context, it) } ?: return tell(context, stationId)
        searched = stationId to now
        search(context, stationId, job)
    }

    /** The route or the trip changed under the search: its distances are of the one just left. */
    fun onRouteBuilt() {
        generation++
        searched = null
        found = null
        withdraw()
    }

    fun reset() {
        onRouteBuilt()
        told.clear()
        kept.clear()
        failed.clear()
    }

    fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)

    private fun tell(context: Context, stationId: String) {
        if (!told.add(stationId)) return
        Log.i(TAG, "The next charging stop is reported out of service")
        Toast.makeText(context, R.string.volt_a6_next_charger_out, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(DriverNotice.CHARGER_OUT)
    }

    private fun ask(context: Context, swap: ChargeSwap) =
        DriverQuestions.board.ask(DriverQuestion.ReplaceCharge(swap)) { answer ->
            if (answer == DriverAnswer.Yes) replace(context, swap) else kept += swap.brokenId
        }

    /** Null when the stops ahead cannot all be placed on the route. */
    private fun job(context: Context, trip: VoltSpareCharge.Trip): Job? {
        val ahead = VoltSpareCharge.pointsAhead()
        val planned = VoltSpareCharge.planned(ahead, trip)?.takeIf { it.isNotEmpty() } ?: return null
        val index = ahead.indexOfFirst { VoltAutoStops.isChargingStop(it) }
        val kms = ahead.map { trip.corridor.kmAhead(it.mLat, it.mLon, trip.destination.remainingKm) ?: return null }
        val estimator = VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio())
        val prefs = VoltDestinationCharge.onRoute(VoltChargeTariffs.plannerPrefs(context))
        return Job(
            trip,
            planned,
            (kms.getOrNull(index - 1) ?: 0.0)..(kms.getOrNull(index + 1) ?: Double.MAX_VALUE),
            ChargeSwapFinder(VoltVehicle.planningProfile(), estimator, prefs),
            VoltDriverChoices.choices.excluded + failed,
        )
    }

    private fun search(context: Context, stationId: String, job: Job) {
        searching = true
        val startedFor = generation
        worker.execute {
            val swap = runCatching { find(job) }.onFailure { Log.e(TAG, "Search failed", it) }.getOrNull()
            main.post {
                searching = false
                if (startedFor != generation) return@post
                Log.i(TAG, "Next charger reported out of service, ${if (swap == null) "nothing" else "one"} instead")
                found = swap?.let { Found(it, job.trip.destination.remainingKm) }
                if (swap == null) tell(context, stationId)
            }
        }
    }

    /** Worker: the best charger, its real access asked to the router, and the choice made again with the answer. */
    private fun find(job: Job): ChargeSwap? {
        val drivenKm = job.trip.corridor.lengthKm - job.trip.destination.remainingKm
        var along = VoltChargeAvailability.mark(stationsAlong(job.trip.corridor))
            .filter { it.station.id !in job.excluded }
        var swap = pick(job, along, drivenKm)
        repeat(MAX_ACCESS_CHECKS) {
            val id = swap?.stop?.stationOnRoute?.station?.id ?: return null
            val unknown = along.filter {
                it.station.id == id && it.nearFastRoad && it.access == AccessCheck.NOT_ASKED
            }
            val ticket = VoltStationAccess.askFromWorker(unknown) ?: return swap
            along = StationAccess.reachable(VoltStationAccess.applied(along, ticket, "instead"), emptySet())
            swap = pick(job, along, drivenKm)
        }
        return swap
    }

    private fun pick(job: Job, along: List<StationOnRoute>, drivenKm: Double): ChargeSwap? = job.finder.find(
        job.trip.rest,
        job.trip.destination,
        job.planned,
        along.map { it.copy(routeKm = it.routeKm - drivenKm) },
        job.between,
    )

    private fun charger(stationId: String): RouteMarkData? =
        VoltSpareCharge.pointsAhead().firstOrNull { VoltAutoStops.chargeEntry(it)?.stationId == stationId }

    private fun replace(context: Context, swap: ChargeSwap) {
        val broken = charger(swap.brokenId) ?: return
        val station = swap.stop.stationOnRoute.station
        val stop = VoltStopAdder.Stop(station.id, station.lat, station.lon, replaces = broken) {
            val mark = VoltStopObjects.of(context, swap.stop)
            VoltAutoStops.put(mark.lat, mark.lon, VoltAutoStops.Entry(station.id, swap.stop, 0))
            mark
        }
        VoltStopAdder.add(context, listOf(stop)) { failedId, _ ->
            if (failedId != null) {
                failed += failedId
                onRouteBuilt()
                return@add
            }
            Log.i(TAG, "Charger replaced at the driver's request")
            for (next in swap.kept) {
                charger(next.stationOnRoute.station.id)?.let { VoltAutoStops.afterCharge(it, next) }
            }
            VoltEnRouteCharge.onStopsChanged(swap.arrivalPercent)
            VoltTripResume.onTripChanged()
        }
    }
}
