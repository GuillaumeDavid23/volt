package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelNow
import fr.hexoria.volt.ev.refuel.FuelProposal
import fr.hexoria.volt.ev.refuel.FuelStopMarks
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelWatch

/** A refuel advised while driving, with the figures of the present moment. */
class PhoneFuelProposal internal constructor(internal val proposal: FuelProposal, nowS: Long) {
    /** The tank may run dry: never shown as a mere advice. */
    val isRisk: Boolean = proposal.need == FuelNeed.BREAKDOWN

    /** Prudent, in steps of 10 km: an estimate is no better. */
    val rangeKm: Int = (proposal.rangeKm / RANGE_STEP_KM).toInt() * RANGE_STEP_KM

    /** Null when no known station helps. */
    val stop: PhoneRefuelStop? = proposal.choice?.let { PhoneRefuelStop(it, nowS) }

    /** The phone has no prices: nothing is known of the stations, which is not « no station ». */
    val hasNoList: Boolean get() = proposal.noList

    private companion object {
        const val RANGE_STEP_KM = 10
    }
}

/**
 * A refuel proposed while driving, the fuel side of [PhoneEnRoute]: VoltEnRouteFuel of Android, over the same
 * [RefuelWatch] (when) and [RefuelAdvisor] (where). Silent without a known fuel level. Main thread only, but for the
 * search.
 */
class PhoneEnRouteFuel internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val refuel: PhoneRefuel,
    private val adder: PhoneStopAdder,
    private val queue: PhoneStopQueue,
    private val announcer: PhoneAnnouncer,
    private val clock: () -> Long,
) {
    private class Search(val remainingKm: Double, val proposal: FuelProposal, val lastStationKm: Double?)

    /** What a search works on, read on the main thread. */
    private class Job(
        val corridor: RouteCorridor,
        val now: FuelNow,
        val request: RefuelAdvisor.Request,
        val secondsPerKm: Double,
    )

    private val voice = PendingAnnouncement()
    private var watch = RefuelWatch()
    private var lookedAtMs: Long? = null
    private var search: Search? = null
    private var searching = false
    private var searchedAtMs: Long? = null
    private var spokenNeed = FuelNeed.NONE

    /** Each route built makes the searches on the one before worthless. */
    private var generation = 0

    /** Stations that could not be added: not proposed again on this trip. */
    private val failed = HashSet<String>()

    /** Fuel stops already passed whose question was asked, by position. */
    private val askedFill = HashSet<Pair<Double, Double>>()

    /** The question waiting for the driver. */
    var proposal: PhoneFuelProposal? = null
        private set

    /** « Avez-vous fait le plein ? », once past a fuel stop: only the driver knows what is in the tank now. */
    var asksIfFilled: Boolean = false
        private set

    /** The sentence of a proposal. */
    var words: ((PhoneFuelProposal) -> String)? = null

    /** To call after [PhoneEnRoute.follow], with the same figures. */
    fun follow(remainingKm: Double, remainingS: Double, completionPercent: Double, speedMps: Double) {
        if (!phone.isNavigating) return
        val now = clock()
        voice.flush(now, speedMps.takeIf { it >= 0 }, announcer::submit)
        if (lookedAtMs?.let { now - it < EVERY_MS } == true) return
        lookedAtMs = now
        if (queue.isBusy) return
        val job = job(VoltVehicle.remainingKm(remainingKm, completionPercent), remainingS, now)
        if (job == null) show(null) else decide(job, now)
    }

    /** Null when there is nothing to judge: no engine, no known level, or a fuel stop already on the way. */
    private fun job(remainingKm: Double, remainingS: Double, now: Long): Job? {
        val vehicle = phone.selected?.takeIf { it.powertrain.burnsFuel } ?: return null
        val route = phone.route?.takeIf { remainingKm > 0 } ?: return null
        askIfFilled()
        if (asksIfFilled) return null
        val use = phone.fuelAhead(remainingKm) ?: return null
        val rangeKm = use.rangeKm ?: return null
        val planned = fuelStops().filterNot { it.passed }
            .mapNotNull { route.kmAhead(it.latitude, it.longitude, remainingKm) }.minOrNull()
        if (planned != null && planned < rangeKm) return null
        return Job(
            route,
            FuelNow(now, remainingKm, rangeKm, use.refuelWithinKm),
            refuel.request(vehicle, use, watch.need),
            remainingS / remainingKm,
        )
    }

    private fun fuelStops() =
        map.points().filter { it.kind == PhonePointKind.STOP && FuelStopMarks.isFuelStop(it.title) }

    private fun askIfFilled() {
        if (asksIfFilled) return
        val passed = fuelStops().firstOrNull { it.passed && (it.latitude to it.longitude) !in askedFill } ?: return
        askedFill += passed.latitude to passed.longitude
        asksIfFilled = true
    }

    private fun decide(job: Job, now: Long) {
        val found = search
        val driven = found?.let { it.remainingKm - job.now.remainingKm } ?: 0.0
        val chosenKm = found?.proposal?.choice?.stop?.kmAhead?.minus(driven)
        val lastStation = found?.lastStationKm?.minus(driven)?.takeIf { it > 0 }
        val verdict = watch.update(job.now, lastStation, chosenKm)
        val proposal = found?.proposal?.after(driven, watch.need, job.now.rangeKm)
        val useful = if (found == null && !refuel.hasPrices) {
            FuelProposal.withoutStations(watch.need, job.now.rangeKm)
        } else {
            proposal?.worthSaying()
        }
        if (verdict == RefuelWatch.Verdict.PROPOSE && useful != null) propose(useful, now) else show(null)
        val every = if (proposal?.choice == null) SEARCH_AGAIN_MS else REFRESH_MS
        val stale = searchedAtMs?.let { now - it > every } != false
        // The need became urgent: the easiest station counts now, not the cheapest.
        val outdated = found != null && found.proposal.need != watch.need && watch.need == FuelNeed.BREAKDOWN
        if (verdict != RefuelWatch.Verdict.NOTHING && (stale || outdated)) search(job, now)
    }

    private fun propose(useful: FuelProposal, now: Long) {
        val asked = PhoneFuelProposal(useful, now / MS_PER_S)
        show(asked)
        if (spokenNeed == FuelNeed.BREAKDOWN || spokenNeed == useful.need) return
        spokenNeed = useful.need
        val text = words?.invoke(asked) ?: return
        val urgency = if (asked.isRisk) AnnouncementUrgency.URGENT else AnnouncementUrgency.SECONDARY
        voice.set(DriverAnnouncement(VOICE_ID, text, urgency, VOICE_VALIDITY_MS), now)
    }

    private fun show(asked: PhoneFuelProposal?) {
        if (asked == null) voice.clear()
        proposal = asked
    }

    private fun search(job: Job, now: Long) {
        if (searching) return
        val prices = refuel.file ?: return
        searching = true
        searchedAtMs = now
        val startedFor = generation
        val excluded = failed.toSet()
        val request = job.request.copy(need = watch.need)
        val keep = search?.proposal?.choice?.stop?.id ?: refuel.firstPlanned
        val at = refuel.localTime()
        map.background {
            val found = find(job, prices, request, at, excluded, keep)
            map.main {
                searching = false
                if (startedFor == generation) search = found
            }
        }
    }

    /** Background. */
    private fun find(
        job: Job,
        prices: FuelPrices,
        request: RefuelAdvisor.Request,
        at: LocalTime,
        excluded: Set<String>,
        keep: String?,
    ): Search {
        val drivenKm = job.corridor.lengthKm - job.now.remainingKm
        val road = PhoneRefuel.Road(job.corridor, drivenKm, job.secondsPerKm)
        return refuel.search(road, prices, request, at, { setOfNotNull(it.proposal.choice?.stop?.id) }) { all ->
            val stops = all.filter { it.id !in excluded }
            // The reserve is kept when a station allows it.
            val calm = job.now.toReserveKm?.takeIf { request.need != FuelNeed.BREAKDOWN }
                ?.let { RefuelAdvisor.choose(stops, request.copy(rangeKm = it), keep) }
            val choice = calm ?: RefuelAdvisor.choose(stops, request, keep)
            Search(
                job.now.remainingKm,
                FuelProposal(request.need, choice, request.rangeKm),
                RefuelAdvisor.lastStationKm(stops, request),
            )
        }
    }

    // The answer

    /** « Continuer »: asked again only when it becomes urgent, or when half of the range is gone. */
    fun goOn() {
        val asked = proposal ?: return
        watch.refused(asked.proposal.rangeKm)
        spokenNeed = FuelNeed.NONE
        show(null)
    }

    /** « Ajouter l'arrêt »: the guidance goes on meanwhile. */
    fun add(shown: PhoneFuelProposal) {
        // What the driver read, not a newer choice.
        val stop = proposal?.stop?.takeIf { it.id == shown.stop?.id } ?: return
        if (queue.isBusy) return
        show(null)
        val added = PhoneStopQueue.Stop(stop.id, stop.latitude, stop.longitude) { adder.addFuelWhileDriving(stop, it) }
        queue.add(listOf(added)) { failedId, _ ->
            search = null
            searchedAtMs = null
            if (failedId != null) {
                failed += failedId
            } else {
                watch.restart()
                spokenNeed = FuelNeed.NONE
            }
        }
    }

    /** The answer to [asksIfFilled]. */
    fun answerFilled(isFull: Boolean) {
        if (!asksIfFilled) return
        asksIfFilled = false
        watch.restart()
        if (isFull) phone.filledUp()
    }

    /** Its station was chosen for the route just left. */
    internal fun routeBuilt() {
        generation++
        search = null
        show(null)
    }

    internal fun stopped() {
        routeBuilt()
        watch = RefuelWatch()
        lookedAtMs = null
        searchedAtMs = null
        spokenNeed = FuelNeed.NONE
        failed.clear()
        askedFill.clear()
        asksIfFilled = false
    }

    private companion object {
        const val VOICE_ID = "volt.fuel.proposal"
        const val VOICE_VALIDITY_MS = 60_000L
        const val MS_PER_S = 1000L

        /** A tank empties slowly: a look every 10 s is enough. */
        const val EVERY_MS = 10_000L
        const val SEARCH_AGAIN_MS = 60_000L
        const val REFRESH_MS = 180_000L
    }
}
