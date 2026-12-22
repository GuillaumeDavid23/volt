package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import fr.hexoria.volt.ev.charge.ChargeWatch
import fr.hexoria.volt.ev.charge.EnRouteChargePlanner
import java.util.concurrent.Executors

/**
 * Alpha 6, section 6: a charge proposed while driving when the arrival falls short. Feeds [ChargeWatch] (when) and
 * [EnRouteChargePlanner] (where) with the route, the stations and the arrival on screen, asks through
 * [DriverQuestions] (phone banner, Android Auto) and adds the accepted stop without leaving the guidance.
 * Main thread only, except the search.
 */
object VoltEnRouteCharge {
    private class Search(val remainingKm: Double, val proposal: ChargeProposal, val lastStationKm: Double?)

    /** What a search works on, read on the main thread. */
    @Suppress("LongParameterList")
    private class Job(
        val corridor: RouteCorridor,
        val drivenKm: Double,
        val rest: List<RouteSegment>,
        val planner: EnRouteChargePlanner,
        val arrival: ArrivalNow,
        val need: ChargeNeed,
        val excluded: Set<String>,
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val voice = PendingAnnouncement()

    private var listening = false
    private var generation = 0
    private var corridor: RouteCorridor? = null
    private var watch: ChargeWatch? = null
    private var lastTickMs = 0L
    private var search: Search? = null
    private var searching = false
    private var searchedAtMs = 0L
    private var spokenNeed = ChargeNeed.NONE

    /** Stations that could not be added to the route: not proposed again on this trip. */
    private val failed = mutableSetOf<String>()

    private var adding: List<ChargeStop> = emptyList()
    private var addingSinceMs = 0L
    private var addedArrival: Double? = null

    /** Level at the destination planned with the stops added while driving; null without any. */
    var plannedArrivalPercent: Double? = null
        private set

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTickMs < TICK_MS) return
        lastTickMs = now
        listen()
        val app = context.applicationContext
        voice.flush(now, speedMps(app), DriverAnnouncements::submit)
        if (adding.isNotEmpty()) {
            followAdding(app, now)
            return
        }
        val prefs = VoltChargeTariffs.plannerPrefs(app)
        val job = job(app, info, prefs, now)
        if (job == null) withdraw() else decide(app, job, prefs, now)
    }

    private fun listen() {
        if (listening) return
        listening = true
        val controller = RoutingController.get()
        controller.addNavigationStateListener { active -> if (!active) reset() }
        controller.addRouteBuiltListener {
            generation++
            corridor = null
            search = null
        }
    }

    private fun reset() {
        generation++
        corridor = null
        watch = null
        search = null
        searchedAtMs = 0
        spokenNeed = ChargeNeed.NONE
        failed.clear()
        adding = emptyList()
        plannedArrivalPercent = null
        voice.clear()
        withdraw()
    }

    /** The trip as it stands, or null when there is nothing to judge: not an electric trip, no level, charging. */
    private fun job(context: Context, info: RoutingInfo, prefs: PlannerPreferences, now: Long): Job? {
        if (!isElectricTrip(context) || VoltChargeStore.active(context) != null) return null
        val remainingKm = VoltNavBattery.remainingKm(info) ?: return null
        val route = corridor ?: Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
            ?.also { corridor = it } ?: return null
        val range = VoltVehicle.arrivalRange(remainingKm, info.totalTimeInSeconds.toDouble()) ?: return null
        val rest = route.segmentsAhead(remainingKm)
        val planner = EnRouteChargePlanner(
            VoltVehicle.planningProfile(),
            VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio()),
            prefs,
        )
        val shown = shownPercent(info) ?: range.centralSocPercent
        val destination = ArrivalNow(now, remainingKm, shown, range.prudentSocPercent)
        val nextStopKm = Framework.nativeGetRoutePoints()
            .filter { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
            .firstNotNullOfOrNull { route.kmAhead(it.mLat, it.mLon, remainingKm) }
        val excluded = VoltDriverChoices.choices.excluded + failed
        val need = watch?.need ?: ChargeNeed.NONE
        val driven = route.lengthKm - remainingKm
        if (nextStopKm == null) return Job(route, driven, rest, planner, destination, need, excluded)
        // With a charge planned ahead, the only question is whether the car reaches it: the rest is planned from there.
        val toStop = planner.at(rest, nextStopKm, destination)
        val leg = EnRouteChargePlanner.until(rest, nextStopKm)
        val legPlanner = EnRouteChargePlanner(
            VoltVehicle.planningProfile(),
            VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio()),
            prefs.copy(arrivalMinSocPercent = prefs.stationMinSocPercent),
        )
        return Job(route, driven, leg, legPlanner, toStop, need, excluded)
    }

    private fun isElectricTrip(context: Context): Boolean {
        val controller = RoutingController.get()
        val drivingRoute = controller.isNavigating && controller.isVehicleRouterType && !controller.isFollowingTrack
        return drivingRoute && VoltGarage.selected(context)?.toEnergyProfile() != null
    }

    /** The arrival on the panel (steadied), so the banner never says another figure. */
    private fun shownPercent(info: RoutingInfo): Double? = when (val e = VoltNavBattery.estimate(info)) {
        is ArrivalEstimate.Ok -> e.socPercent
        is ArrivalEstimate.Low -> e.socPercent
        is ArrivalEstimate.Insufficient -> e.socPercent
        is ArrivalEstimate.ChargingPlanned, null -> null
    }

    private fun decide(context: Context, job: Job, prefs: PlannerPreferences, now: Long) {
        val watch = watch ?: ChargeWatch(prefs.arrivalMinSocPercent, prefs.stationMinSocPercent).also { watch = it }
        val found = search
        val driven = found?.let { it.remainingKm - job.arrival.remainingKm } ?: 0.0
        val lastStation = found?.lastStationKm?.minus(driven)?.takeIf { it > 0 }
        val verdict = watch.update(job.arrival, lastStation)
        val proposal = found?.proposal?.after(driven, watch.need, job.arrival)
        // Without any station that helps, only a real risk is worth a word.
        val useful = proposal?.takeIf { it.first != null || watch.need == ChargeNeed.BREAKDOWN }
        when (verdict) {
            ChargeWatch.Verdict.SEARCH -> Unit
            ChargeWatch.Verdict.PROPOSE -> if (useful != null) propose(context, useful, now) else withdraw()
            else -> withdraw()
        }
        val wanted = verdict == ChargeWatch.Verdict.SEARCH || verdict == ChargeWatch.Verdict.PROPOSE
        if (wanted && now - searchedAtMs > refreshMs(proposal)) search(job, now, watch.need)
    }

    /** A proposal on screen is only looked at again from time to time: it must not change under the driver's eyes. */
    private fun refreshMs(shown: ChargeProposal?) = when {
        shown == null -> SEARCH_AGAIN_MS
        shown.first == null -> EMPTY_REFRESH_MS
        else -> REFRESH_MS
    }

    private fun propose(context: Context, proposal: ChargeProposal, now: Long) {
        DriverQuestions.board.ask(DriverQuestion.AddCharge(proposal)) { answer ->
            if (answer == DriverAnswer.Yes && proposal.added.isNotEmpty()) {
                accept(context, proposal)
            } else {
                Log.i(TAG, "Charge proposal declined at ${proposal.arrivalWithoutPercent}")
                watch?.refused(proposal.arrivalWithoutPercent)
                spokenNeed = ChargeNeed.NONE // asked again only when clearly worse: worth a word then
                voice.clear()
            }
        }
        if (spokenNeed != ChargeNeed.BREAKDOWN && spokenNeed != proposal.need) {
            spokenNeed = proposal.need
            val urgency = if (proposal.need == ChargeNeed.BREAKDOWN) {
                AnnouncementUrgency.URGENT
            } else {
                AnnouncementUrgency.SECONDARY
            }
            val text = VoltQuestionText.spoken(context, proposal)
            voice.set(DriverAnnouncement(VOICE_ID, text, urgency, VOICE_VALIDITY_MS), now)
        }
    }

    private fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)

    private fun search(job: Job, now: Long, need: ChargeNeed) {
        if (searching) return
        searching = true
        searchedAtMs = now
        val startedFor = generation
        worker.execute {
            val found = runCatching { find(job, need) }.onFailure { Log.e(TAG, "Search failed", it) }.getOrNull()
            main.post {
                searching = false
                if (found != null && startedFor == generation) search = found
            }
        }
    }

    /** Worker: the best station, its real access asked to the router, and the choice made again with the answer. */
    private fun find(job: Job, need: ChargeNeed): Search {
        var along = VoltChargeAvailability.mark(VoltRouteCharging.stationsAlong(job.corridor))
            .filter { it.station.id !in job.excluded }
        var request = request(job, along)
        var proposal = job.planner.propose(request, need, job.arrival)
        var checks = 0
        while (checks++ < MAX_ACCESS_CHECKS) {
            val shown = listOfNotNull(proposal.first?.stationOnRoute, proposal.backup).map { it.station.id }
            val unknown = along.filter {
                it.station.id in shown && it.nearFastRoad && it.access == AccessCheck.NOT_ASKED
            }
            val ticket = VoltStationAccess.askFromWorker(unknown) ?: break
            along = StationAccess.reachable(VoltStationAccess.applied(along, ticket, "en route"), emptySet())
            request = request(job, along)
            proposal = job.planner.propose(request, need, job.arrival)
        }
        Log.i(TAG, "Search $need: ${along.size} stations, ${proposal.added.size} added, ${proposal.arrivalPercent} %")
        return Search(job.arrival.remainingKm, proposal, job.planner.lastStationKm(request))
    }

    private fun request(job: Job, along: List<StationOnRoute>): EnRouteChargePlanner.Request {
        val end = job.rest.sumOf { it.lengthKm }
        val ahead = along.map { it.copy(routeKm = it.routeKm - job.drivenKm) }.filter { it.routeKm in 0.0..end }
        return EnRouteChargePlanner.Request(job.rest, job.arrival.percent, ahead)
    }

    private fun accept(context: Context, proposal: ChargeProposal) {
        addedArrival = proposal.arrivalPercent.takeUnless { proposal.atStop }
        adding = proposal.added
        voice.clear()
        DriverQuestions.board.tell(DriverNotice.ADDING_STOP)
        addNext(context, SystemClock.elapsedRealtime())
    }

    private fun addNext(context: Context, now: Long) {
        val stop = adding.firstOrNull() ?: return
        addingSinceMs = now
        val station = stop.stationOnRoute.station
        val mark = VoltStopObjects.of(context, stop)
        // Known before the route is rebuilt: every screen that reads it then shows a charging stop.
        VoltAutoStops.put(mark.lat, mark.lon, VoltAutoStops.Entry(station.id, stop, 0))
        val place = place(station.lat, station.lon)
        val asked =
            Framework.nativeVoltAddStopWhileFollowing(mark.title, mark.subtitle, mark.lat, mark.lon, place)
        if (!asked) addingFailed(context)
    }

    /** Place of a new stop among the intermediate points still ahead, by distance along the route. */
    private fun place(lat: Double, lon: Double): Int {
        val route = corridor ?: return 0
        val remaining = Framework.nativeGetRouteFollowingInfo()?.let(VoltNavBattery::remainingKm) ?: return 0
        val km = route.kmAhead(lat, lon, remaining) ?: return 0
        return Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
            .count { p -> route.kmAhead(p.mLat, p.mLon, remaining)?.let { it < km } == true }
    }

    private fun followAdding(context: Context, now: Long) {
        when (Framework.nativeVoltStopStatus()) {
            STOP_ADDED -> {
                Log.i(TAG, "Charging stop added while driving")
                adding = adding.drop(1)
                watch?.restart()
                spokenNeed = ChargeNeed.NONE
                if (adding.isEmpty()) {
                    addedArrival?.let { plannedArrivalPercent = it }
                    Toast.makeText(context, R.string.volt_a6_stop_added, Toast.LENGTH_LONG).show()
                    DriverQuestions.board.tell(DriverNotice.STOP_ADDED)
                } else {
                    addNext(context, now)
                }
            }

            STOP_BUILDING -> if (now - addingSinceMs > ADD_TIMEOUT_MS) addingFailed(context)

            else -> addingFailed(context)
        }
    }

    /** The present route goes on; another station is looked for. */
    private fun addingFailed(context: Context) {
        adding.firstOrNull()?.let { failed += it.stationOnRoute.station.id }
        Log.w(TAG, "Charging stop not added: the present route goes on")
        adding = emptyList()
        search = null
        searchedAtMs = 0
        Toast.makeText(context, R.string.volt_a6_stop_not_added, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(DriverNotice.STOP_NOT_ADDED)
    }

    private fun speedMps(context: Context): Double? = MwmApplication.from(context).locationHelper.savedLocation
        ?.takeIf { it.hasSpeed() }?.speed?.toDouble()

    private const val TAG = "VoltEnRoute"
    private const val QUESTION_ID = "add-charge"
    private const val VOICE_ID = "volt.charge.proposal"
    private const val VOICE_VALIDITY_MS = 60_000L
    private const val TICK_MS = 2_000L
    private const val SEARCH_AGAIN_MS = 20_000L
    private const val REFRESH_MS = 180_000L
    private const val EMPTY_REFRESH_MS = 60_000L
    private const val MAX_ACCESS_CHECKS = 3

    /** The longest routes take the router over a minute; the car keeps its present guidance meanwhile. */
    private const val ADD_TIMEOUT_MS = 150_000L

    // RoutingManager::VoltStopStatus.
    private const val STOP_BUILDING = 1
    private const val STOP_ADDED = 2
}
