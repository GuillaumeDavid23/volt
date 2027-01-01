package fr.hexoria.volt.phone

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
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import fr.hexoria.volt.ev.charge.ChargeWatch
import fr.hexoria.volt.ev.charge.EnRouteChargePlanner
import fr.hexoria.volt.ev.trip.ReturnWatch
import kotlin.math.roundToInt

/** A charge advised while driving, with the figures of the present moment. */
class PhoneChargeProposal internal constructor(
    internal val proposal: ChargeProposal,
    reportOf: (String, Double) -> PhoneReport,
) {
    private val on: StationOnRoute? = proposal.first?.stationOnRoute

    /** The car may not arrive: never shown as a mere advice. */
    val isRisk: Boolean = proposal.need == ChargeNeed.BREAKDOWN

    /** The levels are those of the next charging stop, not of the destination. */
    val isAtStop: Boolean get() = proposal.atStop
    val percentWithout: Int = proposal.arrivalWithoutPercent.roundToInt()

    /** Null when no known charger helps. */
    val station: PhoneStation? = on?.station?.let(::PhoneStation)
    val km: Int = on?.routeKm.rounded()
    val detourS: Double get() = proposal.detourS
    val chargeS: Double get() = proposal.added.sumOf { it.chargeTimeS }
    val arrivalPercent: Int = (proposal.arrivalPercent ?: 0.0).roundToInt()
    val isAccessToConfirm: Boolean = on?.accessToConfirm == true

    /** What is known of it, never a promise. */
    val report: PhoneReport? = on?.let { reportOf(it.station.id, it.routeKm) }

    /** Another charger within reach, when the first one is not certain or the car may not arrive. */
    val backup: PhoneStation? =
        proposal.backup?.takeIf { isRisk || isAccessToConfirm }?.let { PhoneStation(it.station) }
    val backupKm: Int = proposal.backup?.routeKm.rounded()

    private fun Double?.rounded() = this?.roundToInt()?.coerceAtLeast(1) ?: 0
}

/**
 * A charge proposed while driving when the arrival falls short: VoltEnRouteCharge and VoltStopAdder of Android, over
 * the same [ChargeWatch] (when) and [EnRouteChargePlanner] (where). Main thread only, but for the search.
 */
class PhoneEnRoute internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    private val adder: PhoneStopAdder,
    internal val queue: PhoneStopQueue,
    private val announcer: PhoneAnnouncer,
    private val clock: () -> Long,
) {
    private class Search(val remainingKm: Double, val proposal: ChargeProposal, val lastStationKm: Double?)

    /** What a search works on, read on the main thread. */
    private class Job(
        val corridor: RouteCorridor,
        val drivenKm: Double,
        val rest: List<RouteSegment>,
        val planner: EnRouteChargePlanner,
        val arrival: ArrivalNow,
        val excluded: Set<String>,
        val along: (RouteCorridor) -> List<StationOnRoute>,
    )

    private val voice = PendingAnnouncement()
    private var watch: ChargeWatch? = null
    private var returnWatch: ReturnWatch? = null
    private var lookedAtMs: Long? = null
    private var search: Search? = null
    private var searching = false
    private var searchedAtMs: Long? = null
    private var spokenNeed = ChargeNeed.NONE
    private var remainingKm = 0.0

    /** Each route built makes the searches on the one before worthless. */
    private var generation = 0

    /** Chargers that could not be added: not proposed again on this trip. */
    private val failed = HashSet<String>()

    /** The question waiting for the driver. */
    var proposal: PhoneChargeProposal? = null
        private set

    val isAdding: Boolean get() = queue.isBusy

    /** Called when [proposal] comes, changes or goes. */
    var onChange: (() -> Unit)? = null

    /** For the fuel stops too, added by the same queue. */
    var onNotice: ((PhoneAddNotice) -> Unit)?
        get() = queue.onNotice
        set(value) {
            queue.onNotice = value
        }

    /** The sentence of a proposal. */
    var words: ((PhoneChargeProposal) -> String)? = null

    /** To call at each position of the guidance, with the figures of [VoltPhone.arrival]; no speed is below 0. */
    fun follow(remainingKm: Double, remainingS: Double, completionPercent: Double, speedMps: Double) {
        if (!phone.isNavigating) return
        val now = clock()
        voice.flush(now, speedMps.takeIf { it >= 0 }, announcer::submit)
        if (lookedAtMs?.let { now - it < EVERY_MS } == true) return
        lookedAtMs = now
        this.remainingKm = VoltVehicle.remainingKm(remainingKm, completionPercent)
        queue.follow(this.remainingKm)
        if (isAdding) return
        val vehicle = phone.selected?.takeIf { it.toEnergyProfile() != null }
        val prefs = vehicle?.let { charging.whileDriving(charging.priced(PlannerPreferences.of(it.chargeChoice))) }
            ?.startingFrom(VoltVehicle.freshBattery(clock()))
        val job = prefs?.let { job(it, remainingS, now) }
        if (prefs == null || job == null) show(null) else decide(job, prefs, now)
    }

    /** The trip as it stands, or null when there is nothing to judge: no level, or charging. */
    private fun job(prefs: PlannerPreferences, remainingS: Double, now: Long): Job? {
        if (phone.isAtCharge) return null
        val route = phone.route ?: return null
        val range = VoltVehicle.arrivalRange(remainingKm, remainingS, now) ?: return null
        val rest = route.segmentsAhead(remainingKm)
        val profile = VoltVehicle.planningProfile(now)
        val estimator = VoltVehicle.estimator.withTripRatio(VoltVehicle.inTripRatio())
        val planner = EnRouteChargePlanner(profile, estimator, prefs)
        // The arrival on the panel, so the question never says another figure.
        val shown = when (val e = VoltVehicle.arrivalEstimate(remainingKm, remainingS, false, now)) {
            is ArrivalEstimate.Ok -> e.socPercent
            is ArrivalEstimate.Low -> e.socPercent
            is ArrivalEstimate.Insufficient -> e.socPercent
            else -> range.centralSocPercent
        }
        val destination = ArrivalNow(now, remainingKm, shown, range.prudentSocPercent)
        val driven = route.lengthKm - remainingKm
        val excluded = charging.excluded + failed
        val along = charging.marked(now)
        val stop = map.points().firstOrNull { !it.passed && charging.isCharge(it) }
            ?: return Job(route, driven, rest, planner, destination, excluded, along)
        // A stop the route passes more than once is still a stop: judged at the first pass, it is not reached before.
        val nextStopKm = route.kmAhead(stop.latitude, stop.longitude, remainingKm)
            ?: route.kmOfStops(listOf(stop.latitude to stop.longitude))?.first()?.minus(driven)?.takeIf { it > 0 }
            ?: return null
        // With a charge planned ahead, the only question is whether the car reaches it: the rest is planned from there.
        val leg = EnRouteChargePlanner.until(rest, nextStopKm)
        val toReach = prefs.copy(arrivalMinSocPercent = prefs.stationMinSocPercent)
        return Job(
            route, driven, leg, EnRouteChargePlanner(profile, estimator, toReach),
            planner.at(rest, nextStopKm, destination), excluded, along,
        )
    }

    private fun decide(job: Job, prefs: PlannerPreferences, now: Long) {
        val watch = watch ?: ChargeWatch(
            prefs.arrivalMinSocPercent,
            prefs.stationMinSocPercent,
            charging.seenBeforeLeaving(job.corridor),
        ).also { watch = it }
        watchReturn(job.arrival)
        val found = search
        val driven = found?.let { it.remainingKm - job.arrival.remainingKm } ?: 0.0
        val lastStation = found?.lastStationKm?.minus(driven)?.takeIf { it > 0 }
        val verdict = watch.update(job.arrival, lastStation)
        val proposal = found?.proposal?.after(driven, watch.need, job.arrival)
        // Without any charger that helps, only a real risk is worth a word.
        val useful = proposal?.takeIf { it.first != null || watch.need == ChargeNeed.BREAKDOWN }
        if (verdict == ChargeWatch.Verdict.PROPOSE && useful != null) {
            propose(useful, now)
        } else if (verdict != ChargeWatch.Verdict.SEARCH) {
            show(null)
        }
        val wanted = verdict == ChargeWatch.Verdict.SEARCH || verdict == ChargeWatch.Verdict.PROPOSE
        val every = when {
            proposal == null -> SEARCH_AGAIN_MS
            proposal.first == null -> EMPTY_REFRESH_MS
            else -> REFRESH_MS
        }
        if (wanted && searchedAtMs?.let { now - it <= every } != true) search(job, now, watch.need)
    }

    /** Said once, without a question: the car arrives, but the way back was counted on more. */
    private fun watchReturn(arrival: ArrivalNow) {
        val needed = charging.stay?.returnNeedsPercent()?.takeUnless { arrival.atStop } ?: return
        val watch = returnWatch ?: ReturnWatch().also { returnWatch = it }
        if (watch.update(arrival.atMs, arrival.percent, needed)) onNotice?.invoke(PhoneAddNotice.RETURN_TO_CHECK)
    }

    private fun propose(proposal: ChargeProposal, now: Long) {
        val asked = PhoneChargeProposal(proposal, charging::report)
        show(asked)
        if (spokenNeed == ChargeNeed.BREAKDOWN || spokenNeed == proposal.need) return
        spokenNeed = proposal.need
        val text = words?.invoke(asked) ?: return
        val urgency = if (asked.isRisk) AnnouncementUrgency.URGENT else AnnouncementUrgency.SECONDARY
        voice.set(DriverAnnouncement(VOICE_ID, text, urgency, VOICE_VALIDITY_MS), now)
    }

    private fun show(asked: PhoneChargeProposal?) {
        if (asked == null && proposal == null) return
        if (asked == null) voice.clear()
        proposal = asked
        onChange?.invoke()
    }

    private fun search(job: Job, now: Long, need: ChargeNeed) {
        if (searching) return
        searching = true
        searchedAtMs = now
        val startedFor = generation
        map.background {
            val found = find(job, need)
            map.main {
                searching = false
                if (startedFor == generation) search = found
            }
        }
    }

    /** Background: the best charger, its real access asked to the router, and the choice made again with the answer. */
    private fun find(job: Job, need: ChargeNeed): Search {
        var along = job.along(job.corridor).filter { it.station.id !in job.excluded }
        var request = request(job, along)
        var proposal = job.planner.propose(request, need, job.arrival)
        repeat(MAX_ACCESS_CHECKS) {
            val shown = listOfNotNull(proposal.first?.stationOnRoute, proposal.backup).map { it.station.id }
            val unknown = along.filter {
                it.station.id in shown && it.nearFastRoad && it.access == AccessCheck.NOT_ASKED
            }
            along = StationAccess.reachable(charging.checked(along, unknown) ?: return@repeat, emptySet())
            request = request(job, along)
            proposal = job.planner.propose(request, need, job.arrival)
        }
        return Search(job.arrival.remainingKm, proposal, job.planner.lastStationKm(request))
    }

    private fun request(job: Job, along: List<StationOnRoute>): EnRouteChargePlanner.Request {
        val end = job.rest.sumOf { it.lengthKm }
        val ahead = along.map { it.copy(routeKm = it.routeKm - job.drivenKm) }.filter { it.routeKm in 0.0..end }
        return EnRouteChargePlanner.Request(job.rest, job.arrival.percent, ahead)
    }

    // The answer

    /** « Continuer »: asked again only when it gets clearly worse. */
    fun goOn() {
        val asked = proposal ?: return
        watch?.refused(asked.proposal.arrivalWithoutPercent)
        spokenNeed = ChargeNeed.NONE
        show(null)
    }

    /** « Ajouter l'arrêt »: one after the other, the guidance goes on meanwhile. */
    fun add(shown: PhoneChargeProposal) {
        // What the driver read, not a newer choice.
        val asked = proposal?.takeIf { it.station?.id == shown.station?.id }?.proposal ?: return
        if (isAdding || asked.added.isEmpty()) return
        show(null)
        queue.add(asked.added.map(::queued), ::added)
    }

    private fun queued(stop: ChargeStop): PhoneStopQueue.Stop {
        val station = stop.stationOnRoute.station
        return PhoneStopQueue.Stop(station.id, station.lat, station.lon) { place ->
            // Known before the route is built: every screen that reads it then shows a charge.
            charging.planned(stop)
            adder.addWhileDriving(charging.view(stop), place)
        }
    }

    /** [failedId]: the one that could not be added; those before it stay. */
    private fun added(failedId: String?, count: Int) {
        if (failedId == null || count > 0) watch?.restart()
        if (failedId == null) {
            spokenNeed = ChargeNeed.NONE
        } else {
            failed += failedId
            search = null
            searchedAtMs = null
        }
    }

    /** Its charger was chosen for the route just left. */
    internal fun routeBuilt() {
        generation++
        search = null
        show(null)
    }

    internal fun stopped() {
        routeBuilt()
        watch = null
        returnWatch = null
        lookedAtMs = null
        searchedAtMs = null
        spokenNeed = ChargeNeed.NONE
        failed.clear()
        queue.clear()
        voice.clear()
    }

    private companion object {
        const val VOICE_ID = "volt.charge.proposal"
        const val VOICE_VALIDITY_MS = 60_000L
        const val EVERY_MS = 2_000L
        const val SEARCH_AGAIN_MS = 20_000L

        /** A proposal on screen must not change under the driver's eyes. */
        const val REFRESH_MS = 180_000L
        const val EMPTY_REFRESH_MS = 60_000L
        const val MAX_ACCESS_CHECKS = 3
    }
}
