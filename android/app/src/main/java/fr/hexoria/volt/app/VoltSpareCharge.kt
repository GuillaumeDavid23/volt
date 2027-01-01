package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.app.smart.VoltLiveAdvice
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.SpareCharge
import fr.hexoria.volt.ev.charge.SpareChargeFinder
import fr.hexoria.volt.ev.charge.SpareChargeWatch
import fr.hexoria.volt.ev.smart.LiveProposal
import fr.hexoria.volt.ev.smart.LiveTopic

/**
 * « Recharge plus nécessaire · 18 % à l'arrivée. Retirer l'arrêt ? » while driving, the other way round of
 * [VoltEnRouteCharge]. Only for the next point of the route, when VoltNav put it there: the driver's own chargers, the
 * pinned ones and a charge with a meal are wanted for themselves. The route never changes without a yes. Main thread.
 */
internal object VoltSpareCharge {
    /** The trip at one reading; [destination] is the arrival without any charge. */
    class Trip(val corridor: RouteCorridor, val rest: List<RouteSegment>, val destination: ArrivalNow)

    private const val TAG = "VoltSpare"
    private const val QUESTION_ID = "drop-charge"
    private const val LOOK_MS = 10_000L

    private val watch = SpareChargeWatch()
    private var lookedMs: Long? = null

    /** @param trip null when the levels ahead are not known. */
    fun update(context: Context, trip: Trip?, now: Long) {
        if (trip == null) {
            watch.update(null, now)
            return withdraw()
        }
        if (lookedMs?.let { now - it < LOOK_MS } == true) return
        lookedMs = now
        val spare = watch.update(find(context, trip), now)
        if (spare == null) {
            VoltLiveAdvice.none(now, LiveTopic.CHARGE_USELESS)
            return withdraw()
        }
        val proposal = LiveProposal(LiveTopic.CHARGE_USELESS, spare.stop.station.id)
        if (!VoltLiveAdvice.mayAsk(context, proposal, now)) return withdraw()
        DriverQuestions.board.ask(DriverQuestion.DropCharge(spare)) { answer ->
            if (answer == DriverAnswer.Yes) {
                drop(spare)
            } else {
                keep(listOf(spare.stop.station.id))
                VoltLiveAdvice.refused(context, proposal, now)
            }
        }
    }

    /** The driver was offered to do without these chargers, and keeps them. */
    fun keep(stationIds: List<String>) = stationIds.forEach(watch::keep)

    fun reset() {
        watch.reset()
        VoltLiveAdvice.reset()
        lookedMs = null
        withdraw()
    }

    private fun find(context: Context, trip: Trip): SpareCharge? {
        val ahead = pointsAhead()
        val next = ahead.firstOrNull()?.takeIf { VoltAutoStops.isAuto(it) } ?: return null
        val first = VoltNavTrip.plannedCharge(next)?.takeIf { it.meal == null } ?: return null
        if (VoltDriverChoices.keptStops()(first)) return null
        val planned = planned(ahead, trip)?.map { it.stationOnRoute } ?: return null
        val estimator = VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio())
        val prefs = VoltDestinationCharge.onRoute(VoltChargeTariffs.plannerPrefs(context))
            .startingFrom(VoltVehicle.freshBattery())
        return SpareChargeFinder(VoltVehicle.planningProfile(), estimator, prefs)
            .find(trip.rest, trip.destination, planned, VoltDestinationCharge.returnNeedsPercent())
            ?.let { found ->
                val drivenKm = trip.corridor.lengthKm - trip.destination.remainingKm
                found.copy(kept = found.kept.map { it.fromTheStart(drivenKm) })
            }
    }

    /** The plan counts from the start of the route, not from the car. */
    private fun ChargeStop.fromTheStart(drivenKm: Double) =
        copy(stationOnRoute = stationOnRoute.copy(routeKm = stationOnRoute.routeKm + drivenKm))

    /** The charges at [ahead], counted from the car; null when one is not known. */
    fun planned(ahead: List<RouteMarkData>, trip: Trip): List<ChargeStop>? =
        ahead.filter { VoltAutoStops.isChargingStop(it) }.map { p ->
            val km = trip.corridor.kmAhead(p.mLat, p.mLon, trip.destination.remainingKm) ?: return null
            val charge = VoltNavTrip.plannedCharge(p) ?: return null
            charge.copy(stationOnRoute = charge.stationOnRoute.copy(routeKm = km))
        }

    fun pointsAhead(): List<RouteMarkData> = Framework.nativeGetRoutePoints()
        .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
        .sortedBy { it.mIntermediateIndex }

    /** The guidance goes on from the car to the next points, as after a charge. */
    @VisibleForTesting
    internal fun drop(spare: SpareCharge) {
        val station = spare.stop.station
        val ahead = pointsAhead()
        val next = ahead.firstOrNull()?.takeIf { VoltAutoStops.chargeEntry(it)?.stationId == station.id } ?: return
        if (!VoltChargeOffer.passStop()) return
        Log.i(TAG, "Charge dropped at the driver's request, ${spare.kept.size} left")
        for (stop in spare.kept) {
            (ahead - next).firstOrNull { VoltAutoStops.chargeEntry(it)?.stationId == stop.stationOnRoute.station.id }
                ?.let { VoltAutoStops.afterCharge(it, stop) }
        }
        VoltEnRouteCharge.onStopsChanged(spare.arrivalPercent.takeIf { spare.kept.isNotEmpty() })
        VoltTripResume.onTripChanged()
    }

    private fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)
}
