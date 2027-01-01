package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.voice.spokenContext
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelNow
import fr.hexoria.volt.ev.refuel.FuelProposal
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelWatch
import java.util.concurrent.Executors

/**
 * Alpha 6: a refuel proposed while driving, the fuel side of [VoltEnRouteCharge]. [RefuelWatch] says when,
 * [RefuelAdvisor] where; asked once through [DriverQuestions] (phone banner, Android Auto). Silent without a known
 * fuel level; without a prices file only a real risk of running dry is said, without a station:
 * nothing is made up. Main thread only, except the search.
 */
object VoltEnRouteFuel {
    private class Search(val remainingKm: Double, val proposal: FuelProposal, val lastStationKm: Double?)

    private class Job(
        val corridor: RouteCorridor,
        val now: FuelNow,
        val request: RefuelAdvisor.Request,
        val secondsPerKm: Double,
        val tolledKm: Double?,
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val voice = PendingAnnouncement()

    private var listening = false
    private var generation = 0
    private var corridor: RouteCorridor? = null
    private var watch = RefuelWatch()
    private var lastTickMs = 0L
    private var search: Search? = null
    private var searching = false
    private var searchedAtMs = 0L
    private var spokenNeed = FuelNeed.NONE
    private val failed = mutableSetOf<String>()

    /** Fuel stops already passed whose question was asked, by position. */
    private val askedFill = mutableSetOf<Pair<Double, Double>>()
    private var waitingFill = false

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val app = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        VoltStopAdder.tick(app, now)
        voice.flush(now, speedMps(app), DriverAnnouncements::submit)
        if (now - lastTickMs < TICK_MS) return
        lastTickMs = now
        listen()
        if (VoltStopAdder.busy) return
        val job = job(app, info, now)
        if (job == null) withdraw() else decide(app, job, now)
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
        controller.addRouteBuiltListener {
            generation++
            corridor = null
            search = null
            // Its station was chosen for the route just left.
            withdraw()
        }
    }

    private fun reset() {
        generation++
        corridor = null
        watch = RefuelWatch()
        search = null
        searchedAtMs = 0
        spokenNeed = FuelNeed.NONE
        failed.clear()
        askedFill.clear()
        waitingFill = false
        voice.clear()
        withdraw()
        DriverQuestions.board.withdraw(DriverQuestion.FuelFilled.id)
    }

    /** Null when there is nothing to judge: no engine, no known level, or a fuel stop already on the way. */
    private fun job(context: Context, info: RoutingInfo, nowMs: Long): Job? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel && isDriving() } ?: return null
        if (askIfFilled(context)) return null
        val remainingKm = VoltNavBattery.remainingKm(info)?.takeIf { it > 0 } ?: return null
        val route = corridor ?: Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
            ?.also { corridor = it } ?: return null
        val use = VoltFuel.outlook(context, route.segmentsAhead(remainingKm))?.fuel ?: return null
        val rangeKm = use.rangeKm ?: return null
        val planned = VoltFuelStops.onRoute().filterNot { it.mIsPassed }
            .mapNotNull { route.kmAhead(it.mLat, it.mLon, remainingKm) }.minOrNull()
        if (planned != null && planned < rangeKm) return null
        return Job(
            route,
            FuelNow(nowMs, remainingKm, rangeKm, use.refuelWithinKm),
            VoltFuelStops.request(context, vehicle, use, watch.need),
            info.totalTimeInSeconds / remainingKm,
            VoltFuelStops.tolledKm(Framework.nativeGetRouteSummary()?.toList()),
        )
    }

    private fun isDriving(): Boolean {
        val controller = RoutingController.get()
        return controller.isNavigating && controller.isVehicleRouterType && !controller.isFollowingTrack
    }

    /** Past a fuel stop only the driver knows what is in the tank: nothing is proposed before the answer. */
    private fun askIfFilled(context: Context): Boolean {
        if (waitingFill) return true
        val passed = VoltFuelStops.onRoute().firstOrNull { it.mIsPassed && (it.mLat to it.mLon) !in askedFill }
            ?: return false
        askedFill += passed.mLat to passed.mLon
        waitingFill = true
        DriverQuestions.board.ask(DriverQuestion.FuelFilled) { answer ->
            waitingFill = false
            watch.restart()
            if (answer == DriverAnswer.Yes) VoltFuel.filledUp(context)
        }
        return true
    }

    private fun decide(context: Context, job: Job, now: Long) {
        val found = search
        val driven = found?.let { it.remainingKm - job.now.remainingKm } ?: 0.0
        val chosenKm = found?.proposal?.choice?.stop?.kmAhead?.minus(driven)
        val lastStation = found?.lastStationKm?.minus(driven)?.takeIf { it > 0 }
        val verdict = watch.update(job.now, lastStation, chosenKm)
        val proposal = found?.proposal?.after(driven, watch.need, job.now.rangeKm)
        val useful = if (found == null && VoltFuelPrices.missing) {
            FuelProposal.withoutStations(watch.need, job.now.rangeKm)
        } else {
            proposal?.worthSaying()
        }
        if (verdict == RefuelWatch.Verdict.PROPOSE && useful != null) propose(context, useful, now) else withdraw()
        val stale = now - searchedAtMs > if (proposal?.choice == null) SEARCH_AGAIN_MS else REFRESH_MS
        // The need became urgent: the easiest station counts now, not the cheapest.
        val outdated = found != null && found.proposal.need != watch.need && watch.need == FuelNeed.BREAKDOWN
        if (verdict != RefuelWatch.Verdict.NOTHING && (stale || outdated)) search(context, job, now)
    }

    private fun propose(context: Context, proposal: FuelProposal, now: Long) {
        DriverQuestions.board.ask(DriverQuestion.AddFuel(proposal)) { answer ->
            val choice = proposal.choice
            if (answer == DriverAnswer.Yes && choice != null) {
                val stop = VoltStopAdder.Stop(choice.stop.id, choice.stop.lat, choice.stop.lon) {
                    VoltFuelStops.mark(context, choice)
                }
                VoltStopAdder.add(context, listOf(stop)) { failedId, _ -> added(failedId) }
            } else {
                Log.i(TAG, "Refuel declined with ${proposal.rangeKm} km left")
                watch.refused(proposal.rangeKm)
                spokenNeed = FuelNeed.NONE
            }
            voice.clear()
        }
        if (spokenNeed != FuelNeed.BREAKDOWN && spokenNeed != proposal.need) {
            spokenNeed = proposal.need
            val urgency = if (proposal.need == FuelNeed.BREAKDOWN) {
                AnnouncementUrgency.URGENT
            } else {
                AnnouncementUrgency.SECONDARY
            }
            val text = VoltQuestionText.spoken(spokenContext(context), proposal)
            voice.set(DriverAnnouncement(VOICE_ID, text, urgency, VOICE_VALIDITY_MS), now)
        }
    }

    private fun added(failedId: String?) {
        search = null
        searchedAtMs = 0
        if (failedId != null) {
            failed += failedId
        } else {
            watch.restart()
            spokenNeed = FuelNeed.NONE
        }
    }

    private fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)

    private fun search(context: Context, job: Job, now: Long) {
        if (searching) return
        val prices = VoltFuelPrices.current(context) ?: return
        searching = true
        searchedAtMs = now
        val startedFor = generation
        val excluded = failed.toSet()
        val request = job.request.copy(need = watch.need)
        val keep = search?.proposal?.choice?.stop?.id ?: VoltFuelPlan.firstStation()
        worker.execute {
            val found = runCatching {
                val from = VoltFuelSearch(
                    job.corridor,
                    job.corridor.lengthKm - job.now.remainingKm,
                    prices,
                    request,
                    job.secondsPerKm,
                    job.tolledKm,
                )
                from.checked(
                    pick = { all ->
                        val stops = all.filter { it.id !in excluded }
                        // The reserve is kept when a station allows it.
                        val calm = job.now.toReserveKm
                            ?.let { RefuelAdvisor.choose(stops, request.copy(rangeKm = it), keep) }
                            ?.takeIf { request.need != FuelNeed.BREAKDOWN }
                        val choice = calm ?: RefuelAdvisor.choose(stops, request, keep)
                        Search(
                            job.now.remainingKm,
                            FuelProposal(request.need, choice, request.rangeKm),
                            RefuelAdvisor.lastStationKm(stops, request),
                        )
                    },
                    idsOf = { setOfNotNull(it.proposal.choice?.stop?.id) },
                )
            }.onFailure { Log.e(TAG, "Search failed", it) }.getOrNull()
            main.post {
                searching = false
                if (found != null && startedFor == generation) search = found
            }
        }
    }

    private fun speedMps(context: Context): Double? = MwmApplication.from(context).locationHelper.savedLocation
        ?.takeIf { it.hasSpeed() }?.speed?.toDouble()

    private const val TAG = "VoltEnRouteFuel"
    private const val QUESTION_ID = "add-fuel"
    private const val VOICE_ID = "volt.fuel.proposal"
    private const val VOICE_VALIDITY_MS = 60_000L

    /** A tank empties slowly: a look every 10 s is enough. */
    private const val TICK_MS = 10_000L
    private const val SEARCH_AGAIN_MS = 60_000L
    private const val REFRESH_MS = 180_000L
}
