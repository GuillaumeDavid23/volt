package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.voice.spokenContext
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ArrivalEstimate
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
import fr.hexoria.volt.ev.charge.ChargeAhead
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import fr.hexoria.volt.ev.charge.ChargeWatch
import fr.hexoria.volt.ev.charge.EnRouteChargePlanner
import fr.hexoria.volt.ev.trip.ReturnWatch
import fr.hexoria.volt.ev.trip.TripPreparation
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
        val afterCharges: Double? = null,
        /** The arrival is at the nearest place the stop can be: good for an alert, never told as the level there. */
        val nearestOnly: Boolean = false,
        /** The trip up to the destination, when a charge is planned on it. */
        val whole: VoltSpareCharge.Trip? = null,
        /** The arrival is under the floor on a route just changed: said at once ([VoltBuiltRoute]). */
        val uncovered: Boolean = false,
        /** Level at the end of [rest] without charging: that of [arrival], unless it is further on. */
        val endPercent: Double = arrival.percent,
        /** Charges on [rest] to keep. */
        val planned: List<StationOnRoute> = emptyList(),
    )

    /** Replaced by JVM tests. */
    @VisibleForTesting
    internal var stationsAlong: (RouteCorridor) -> List<StationOnRoute> = VoltRouteCharging::stationsAlong

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val voice = PendingAnnouncement()

    private var listening = false
    private var generation = 0
    private var corridor: RouteCorridor? = null
    private var watch: ChargeWatch? = null
    private var lastTickMs = 0L

    /** The next charging stop at the last update, null without one. */
    private var tickedStop: String? = null
    private var search: Search? = null
    private var searching = false

    /** The first levels on the present route are in the log. */
    private var told = false
    private var searchedAtMs = 0L
    private var spokenNeed = ChargeNeed.NONE

    /** Stations that could not be added to the route: not proposed again on this trip. */
    private val failed = mutableSetOf<String>()

    /** What the watch makes of the arrival; null outside an electric trip. */
    internal val need: ChargeNeed? get() = watch?.need

    /** The arrival at the next planned stop from the level now; null without a stop ahead, or when nothing is known. */
    internal var nextStopArrival: ArrivalNow? = null
        @VisibleForTesting set

    /** Level at the destination after the planned charges, from the level now; null like [nextStopArrival]. */
    internal var arrivalAfterCharges: Double? = null
        @VisibleForTesting set

    /**
     * The route has a charging stop ahead whose distance cannot be told (the road passes near it more than once): the
     * levels after it are not known, and the plan's are of before leaving.
     */
    private var stopUnplaced = false

    /** At a charger, or just gone, without a charge followed: the plan counts on one, the level now knows of none. */
    private var waitingCharge = false

    /** The levels ahead cannot be told now: the plan's figures would pass for them, and are often better. */
    internal val aheadUnknown: Boolean get() = stopUnplaced || waitingCharge

    /** The energy counted on for the way back, watched apart: never a breakdown. */
    private var returnWatch: ReturnWatch? = null

    /** Level at the destination planned with the stops added while driving; null without any. */
    var plannedArrivalPercent: Double? = null
        private set

    /** The rest of the trip was worked out again after a charge: [arrivalPercent] with the stops then on the route. */
    @MainThread
    internal fun afterCharge(arrivalPercent: Double) {
        if (RoutingController.get().isNavigating) plannedArrivalPercent = arrivalPercent
    }

    /** A charge was taken off or replaced while driving: the arrival is [arrivalPercent] with those now ahead. */
    @MainThread
    internal fun onStopsChanged(arrivalPercent: Double?) {
        plannedArrivalPercent = arrivalPercent
        watch?.restart()
    }

    /** The stops changed in guidance: the battery is checked on the route really built, from its first figures. */
    @MainThread
    internal fun onOtherRoute(building: Boolean) {
        VoltBuiltRoute.changed(building)
        corridor = null
        search = null
        generation++
        searchedAtMs = 0
        lastTickMs = 0
    }

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val now = SystemClock.elapsedRealtime()
        val nextCharge = Framework.nativeGetRoutePoints()
            .firstOrNull { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
        val nextStop = nextCharge?.let { VoltNavTrip.stopId(it) }
        // At once for another stop: what is known is about the last one, and the plan showed through until then.
        if (now - lastTickMs < TICK_MS && nextStop == tickedStop) return
        lastTickMs = now
        tickedStop = nextStop
        listen()
        val app = context.applicationContext
        voice.flush(now, speedMps(app), DriverAnnouncements::submit)
        VoltStopAdder.tick(app, now)
        if (VoltStopAdder.busy) {
            VoltNextStopStatus.withdraw()
            return VoltRoadLevel.withdraw()
        }
        val prefs = VoltDestinationCharge.whileDriving(VoltChargeTariffs.plannerPrefs(app))
            .startingFrom(VoltVehicle.freshBattery())
        val job = job(app, info, prefs, now)
        nextStopArrival = job?.arrival?.takeIf { it.atStop && !job.nearestOnly }
        arrivalAfterCharges = job?.afterCharges
        if (job != null && !told) tell(job)
        // Not once at the charger, nor while a charge is followed.
        val nextCharger = nextCharge?.takeIf { job != null }?.let { VoltAutoStops.chargeEntry(it) }?.stationId
        VoltNextStopStatus.check(app, nextCharger, job?.whole, now)
        if (job == null) withdraw() else decide(app, uncovered(job, prefs) ?: job, prefs, now)
        VoltSpareCharge.update(app, job?.whole?.takeIf { watch?.need == ChargeNeed.NONE }, now)
        val reserve = if (job?.arrival?.atStop == true) prefs.stationMinSocPercent else prefs.arrivalMinSocPercent
        VoltRoadLevel.onNavigationUpdate(app, info, job?.arrival, reserve)
    }

    /** Once a route: its first levels, to compare with those the driver accepted ([VoltChargeReplan]). */
    private fun tell(job: Job) {
        told = true
        val at = job.arrival
        val level = VoltVehicle.freshBattery()?.socPercent
        Log.i(
            TAG,
            "Route of ${job.corridor.lengthKm} km from $level %: ${at.percent} % in ${at.remainingKm} km " +
                "(stop: ${at.atStop}), ${job.afterCharges} % at the end",
        )
    }

    private fun listen() {
        if (listening) return
        listening = true
        val controller = RoutingController.get()
        controller.addNavigationStateListener { active ->
            if (!active) {
                reset()
                DriverQuestions.alert.forget(QUESTION_ID)
            }
        }
        controller.addRouteBuiltListener { onRouteBuilt() }
    }

    /**
     * Another route: everything is worked out again on it, at the next update. The arrivals shown stay until then: the
     * figures of the preparation came back for a second at each new route.
     */
    @VisibleForTesting
    internal fun onRouteBuilt() {
        generation++
        corridor = null
        told = false
        lastTickMs = 0
        search = null
        // Its station was chosen for the route just left.
        withdraw()
        VoltNextStopStatus.onRouteBuilt()
        VoltBuiltRoute.onRouteBuilt()
    }

    @VisibleForTesting
    internal fun reset() {
        generation++
        corridor = null
        nextStopArrival = null
        arrivalAfterCharges = null
        stopUnplaced = false
        waitingCharge = false
        watch = null
        returnWatch = null
        search = null
        searchedAtMs = 0
        spokenNeed = ChargeNeed.NONE
        failed.clear()
        VoltNextStopStatus.reset()
        VoltStopAdder.cancel()
        VoltSpareCharge.reset()
        VoltBuiltRoute.forget()
        plannedArrivalPercent = null
        voice.clear()
        withdraw()
        VoltRoadLevel.withdraw()
    }

    /** Null when one is not known, by its place or its target: the level after them all is not known either. */
    private fun chargesAhead(route: RouteCorridor, stops: List<RouteMarkData>, remainingKm: Double) =
        stops.mapNotNull { stop ->
            val km = route.kmAhead(stop.mLat, stop.mLon, remainingKm)
            val charge = VoltNavTrip.plannedCharge(stop)
            if (km != null && charge != null) ChargeAhead(km, charge.departureSocPercent) else null
        }.takeIf { it.size == stops.size }

    /** The first time the route passes near [stop]: it is not reached before. Null when that is behind the car. */
    private fun kmAtLeast(route: RouteCorridor, stop: RouteMarkData, drivenKm: Double): Double? =
        route.kmOfStops(listOf(stop.mLat to stop.mLon))?.first()?.minus(drivenKm)?.takeIf { it > 0 }

    /**
     * The trip as it stands, or null when there is nothing to judge: not an electric trip, no level, charging. A stop
     * that cannot be placed is still a stop: without it, a charge already added was asked again.
     */
    private fun job(context: Context, info: RoutingInfo, prefs: PlannerPreferences, now: Long): Job? {
        stopUnplaced = false
        waitingCharge = false
        if (!isElectricTrip(context)) return null
        if (charging(context)) {
            waitingCharge = VoltChargeStore.active(context) == null
            return null
        }
        val stops = Framework.nativeGetRoutePoints().filter { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
        // Until the route can be read, no stop has a place on it.
        stopUnplaced = stops.isNotEmpty()
        val remainingKm = VoltNavBattery.remainingKm(info) ?: return null
        val route = corridor ?: Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
            ?.also { corridor = it } ?: return null
        stopUnplaced = false
        val range = VoltVehicle.arrivalRange(remainingKm, info.totalTimeInSeconds.toDouble()) ?: return null
        val rest = route.segmentsAhead(remainingKm)
        val planner = planner(prefs)
        val shown = shownPercent(info) ?: range.centralSocPercent
        val destination = ArrivalNow(now, remainingKm, shown, range.prudentSocPercent)
        val excluded = VoltDriverChoices.choices.excluded + failed
        val need = watch?.need ?: ChargeNeed.NONE
        val job = Job(route, route.lengthKm - remainingKm, rest, planner, destination, need, excluded)
        return if (stops.isEmpty()) job else toNextStop(job, stops, prefs)
    }

    /**
     * [trip] with charges planned ahead: the only question is whether the car reaches the first one, the rest is
     * planned from there. Null when the route already went past every place it can be.
     */
    private fun toNextStop(trip: Job, stops: List<RouteMarkData>, prefs: PlannerPreferences): Job? {
        val remainingKm = trip.arrival.remainingKm
        val kms = stops.map { trip.corridor.kmAhead(it.mLat, it.mLon, remainingKm) }
        stopUnplaced = null in kms
        val km = kms.first() ?: kmAtLeast(trip.corridor, stops.first(), trip.drivenKm) ?: return null
        val charges = chargesAhead(trip.corridor, stops, remainingKm)
        return Job(
            trip.corridor,
            trip.drivenKm,
            EnRouteChargePlanner.until(trip.rest, km),
            planner(prefs.copy(arrivalMinSocPercent = prefs.stationMinSocPercent)),
            trip.planner.at(trip.rest, km, trip.arrival).copy(stopId = VoltNavTrip.stopId(stops.first())),
            trip.need,
            trip.excluded,
            charges?.let { trip.planner.afterCharges(trip.rest, it, trip.arrival) },
            nearestOnly = kms.first() == null,
            whole = VoltSpareCharge.Trip(trip.corridor, trip.rest, trip.arrival).takeIf { !stopUnplaced },
        )
    }

    /**
     * At a planned charger, or just gone with the new level still asked: the level known is the one before the charge,
     * and says nothing about the rest of the trip.
     */
    private fun charging(context: Context): Boolean = VoltChargeStore.active(context) != null ||
        VoltLevelQuestions.awaitingCharge || VoltChargeOffer.reachedStop(context) != null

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

    /**
     * [job] on the first stretch the battery does not cover, on a route whose stops just changed; null when it holds.
     * After the next charge, the whole trip is planned again around the stops already there.
     */
    private fun uncovered(job: Job, prefs: PlannerPreferences): Job? {
        // Until every stop has its place, nothing is said: it is looked at again.
        if (job.whole == null && job.arrival.atStop) return null
        val trip = job.whole ?: VoltSpareCharge.Trip(job.corridor, job.rest, job.arrival)
        val gap = VoltBuiltRoute.gap(trip, prefs) ?: return null
        val shown = job.arrival
        val (rest, planner) = if (gap.next) job.rest to job.planner else trip.rest to planner(prefs)
        return Job(
            job.corridor,
            job.drivenKm,
            rest,
            planner,
            // The level on screen for the next arrival; further on, none is shown yet.
            if (gap.next) {
                shown.copy(prudentPercent = gap.prudentPercent)
            } else {
                ArrivalNow(shown.atMs, trip.destination.remainingKm, gap.percent, gap.prudentPercent)
            },
            ChargeNeed.BREAKDOWN,
            job.excluded,
            uncovered = true,
            endPercent = if (gap.next) shown.percent else trip.destination.percent,
            planned = if (gap.next) emptyList() else plannedOn(trip),
        )
    }

    private fun plannedOn(trip: VoltSpareCharge.Trip): List<StationOnRoute> =
        VoltSpareCharge.planned(VoltSpareCharge.pointsAhead(), trip).orEmpty().map { it.stationOnRoute }

    private fun planner(prefs: PlannerPreferences) = EnRouteChargePlanner(
        VoltVehicle.planningProfile(),
        VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio()),
        prefs,
    )

    private fun decide(context: Context, job: Job, prefs: PlannerPreferences, now: Long) {
        val watch = watch ?: ChargeWatch(
            prefs.arrivalMinSocPercent,
            prefs.stationMinSocPercent,
            seenBeforeLeaving(job.corridor),
        ).also { watch = it }
        watchReturn(context, job.arrival)
        val found = search
        val driven = found?.let { it.remainingKm - job.arrival.remainingKm } ?: 0.0
        val lastStation = found?.lastStationKm?.minus(driven)?.takeIf { it > 0 }
        val verdict = if (job.uncovered) watch.uncovered(job.arrival) else watch.update(job.arrival, lastStation)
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

    /** The arrivals of the trip sheet, when it was made for this route with the real level. */
    private fun seenBeforeLeaving(route: RouteCorridor): (Boolean) -> Double? {
        val legs = VoltTripPrep.lastCheck?.legs.orEmpty()
        val same = legs.isNotEmpty() && TripPreparation.sameRoute(legs.last().endKm, route.lengthKm)
        if (!same || VoltTripPrep.isAssumingFull()) return { null }
        return { atStop -> (if (atStop) legs.first() else legs.last()).socArrival }
    }

    /** Said once, without a question: the car arrives, but the way back was counted on more. */
    private fun watchReturn(context: Context, arrival: ArrivalNow) {
        if (arrival.atStop) return
        val needed = VoltDestinationCharge.returnNeedsPercent() ?: return
        val watch = returnWatch ?: ReturnWatch().also { returnWatch = it }
        if (!watch.update(arrival.atMs, arrival.percent, needed)) return
        Log.i(TAG, "Way back short: ${arrival.percent} % on arriving, $needed % counted on")
        Toast.makeText(context, R.string.volt_a6_return_to_check, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(DriverNotice.RETURN_TO_CHECK)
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
                VoltBuiltRoute.forget()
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
            val text = VoltQuestionText.spoken(spokenContext(context), proposal)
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
        var along = VoltChargeAvailability.mark(stationsAlong(job.corridor))
            .filter { it.station.id !in job.excluded }
        var request = request(job, along)
        var proposal = job.planner.propose(request, need, job.arrival)
        // A battery that does not hold is said now: one answer of the router, not up to three.
        var checks = if (job.uncovered) MAX_ACCESS_CHECKS - 1 else 0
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
        return EnRouteChargePlanner.Request(job.rest, job.endPercent, ahead, job.planned)
    }

    private fun accept(context: Context, proposal: ChargeProposal) {
        voice.clear()
        val stops = proposal.added.map { stop ->
            val station = stop.stationOnRoute.station
            VoltStopAdder.Stop(station.id, station.lat, station.lon) {
                val mark = VoltStopObjects.of(context, stop)
                // Known before the route is rebuilt: every screen that reads it then shows a charging stop.
                VoltAutoStops.put(mark.lat, mark.lon, VoltAutoStops.Entry(station.id, stop, 0))
                mark
            }
        }
        VoltStopAdder.add(context, stops) { failedId, addedCount ->
            if (addedCount > 0 && failedId != null) {
                watch?.restart()
                proposal.arrivalWith(addedCount)?.let { plannedArrivalPercent = it }
            }
            if (failedId == null) {
                watch?.restart()
                spokenNeed = ChargeNeed.NONE
                proposal.arrivalPercent.takeUnless { proposal.atStop }?.let { plannedArrivalPercent = it }
            } else {
                failed += failedId
                search = null
                searchedAtMs = 0
            }
        }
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
}
