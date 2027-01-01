package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoiceExplainer
import fr.hexoria.volt.ev.charge.ChoiceReason
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.ExclusionRescue
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumedStops
import fr.hexoria.volt.ev.trip.RoadDetours
import fr.hexoria.volt.ev.trip.StopPruning
import fr.hexoria.volt.ev.trip.StopReplacement
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.TripRequest
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * One preparation cycle for an electric car trip (replaces the « add stops after the route » of Alpha 1-3):
 *
 * 1. the router builds the route without charging stops (it is needed: the energy depends on its roads);
 * 2. the departure level is an input: fresh validated reading, else the driver is asked before anything is planned;
 * 3. the planner chooses chargers on a worker thread, tagged with a generation: an answer for a trip that changed
 *    meanwhile (destination, level, vehicle, options, chosen alternative) is dropped;
 * 4. VoltNav's own stops are replaced in one go (the driver's stops are kept) and the router builds once more;
 * 5. that final route is checked leg by leg; short of the margins, the plan is made again (at most twice).
 *
 * Start is only allowed on the final result (state [PrepState.Ready]). A level change re-plans on the route already
 * built, without asking the router again unless the stops change.
 */
@Suppress("LargeClass") // The state of one preparation: its steps already have their own classes.
object VoltTripPrep {
    private const val TAG = "VoltTrip"
    internal val worker = Executors.newSingleThreadExecutor()
    internal val main = Handler(Looper.getMainLooper())

    val prep = TripPreparation()
    internal var appContext: Context? = null
        private set
    private val listeners = mutableListOf<() -> Unit>()

    /** Corridor the current plan was made on, reused when only the level changes. */
    internal var planCorridor: RouteCorridor? = null
        private set

    /** Stops VoltNav just put on the route, waiting for the router: (lat, lon) keys in route order. */
    private var expected: List<String>? = null

    /**
     * Chargers the driver chose (« Remplacer ») or took off for this destination, and those VoltNav left out: kept by
     * every later plan of the trip, a replan from the position included, and on disk ([VoltDriverChoices]).
     */
    private val choices get() = VoltDriverChoices.choices
    internal val excluded: Set<String> get() = choices.excluded

    /** The driver chose to simulate a full departure for this destination; never stored as a reading. */
    private var assumeFullFor: String? = null

    var lastPlan: ChargePlan? = null
        private set
    var lastCheck: PlanCheckResult? = null
        private set

    /**
     * Every route proposed for the current request, with its charging plan: the one model the comparison, the
     * summary and the energy line read. The active one is replaced by the checked figures of the route built through
     * its stops (see [VoltRouteAlternatives] for the others).
     */
    val options = TripOptions { VoltMealStay.seconds().toDouble() }

    /**
     * Vehicle model of the current plan (capacity from the battery's health when known): the route check and the
     * stop energies use the same one as the planner, never the nominal one.
     */
    private var planProfile: VehicleProfile? = null
    internal fun profileOfPlan(): VehicleProfile = planProfile ?: VoltVehicle.planningProfile()

    internal val trace = VoltPrepTrace(TAG)

    /** Changed by the emulator scenario « slow repair » of the debug build only (VoltScenarioReceiver). */
    internal var stopObject: (Context, ChargeStop) -> MapObject = VoltStopObjects::of

    @Volatile
    internal var beforePlanning: () -> Unit = {}

    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        RoutingController.get().addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuilt() = this@VoltTripPrep.onRouteBuilt()

                // The controller updates its state after the listeners: look once it has.
                override fun onRouteFailed(resultCode: Int) {
                    main.post { this@VoltTripPrep.onRouteFailed(resultCode) }
                }

                override fun onRouteVariantsReady() = VoltTripVariants.onReady()
            },
        )
        trace.watch()
        RoutingController.get().addNavigationStateListener {
            if (it) {
                trace.reset()
                VoltResumedStops.settled()
                VoltDeparture.onStarted()
            } else {
                // Back to the plan (a stop added or taken off on the way): the driver's route stays theirs.
                forgetTrip(routeToo = !RoutingController.get().isPlanning)
            }
        }
        VoltTripStations.watch()
        VoltEnergyColoring.watch(context)
    }

    @JvmStatic
    fun addListener(l: () -> Unit) {
        listeners += l
    }

    @JvmStatic
    fun removeListener(l: () -> Unit) {
        listeners -= l
    }

    private fun notifyListeners() {
        if (applies()) VoltRouteChoice.judge(prep.state, planCorridor?.lengthKm, finishKey(), options)
        listeners.toList().forEach { it() }
    }

    fun notifyChanged() = notifyListeners()

    /**
     * Alternative picked in the comparison while VoltNav's stops hid the router's alternatives, and the trip it is
     * one of: never applied to another trip, nor kept once the route without the stops has failed.
     */
    private var pendingVariant: Pair<TripRequest, Int>? = null

    /**
     * Makes [option] the trip's route. When the router cannot take it now (it is building), VoltNav's charging stops
     * are taken off first and the choice is applied on the next result.
     */
    @JvmStatic
    fun chooseAlternative(option: TripOption) {
        VoltGuidanceReturn.onRouteChosen()
        if (option.id.generation != options.generation || !stillAsked(prep.state.generation)) return
        VoltPreferredRoute.driverChose()
        // Its outcome is told: the route planned and ready, or why it could not be (never a silent return).
        VoltRouteChoice.chose(option, finishKey(), prep.state.generation)
        select(option)
    }

    internal fun select(option: TripOption) {
        val direct = VoltAutoStops.ahead().isEmpty()
        val roads = VoltRouteAlternatives.corridor(option)
        if ((direct || roads != null) && VoltRouteAlternatives.select(option)) {
            // Shown and announced by the router; with chargers on the way, it only keeps the choice for its next
            // build: the route is planned on its known roads, then built once through its own chargers.
            if (!direct && roads != null) {
                expected = null
                start(roads, false)
            }
            return
        }
        pendingVariant = appContext?.let(VoltTripInputs::asked)?.let { it to option.variant }
        VoltAutoStops.ahead().map { it.mIntermediateIndex }.sortedDescending()
            .forEach { Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, it) }
        VoltAutoStops.clear()
        RoutingController.get().checkAndBuildRoute()
    }

    /** Electric car route being planned: the only case the cycle applies to. */
    @JvmStatic
    fun applies(): Boolean {
        val c = RoutingController.get()
        val ctx = appContext ?: return false
        return c.isPlanning && c.isVehicleRouterType && !c.isFollowingTrack &&
            VoltGarage.selected(ctx)?.toEnergyProfile() != null
    }

    /** Start allowed: not an electric trip, or its final result is there (that of a resumed trip, never a gap). */
    @JvmStatic
    fun canStart(): Boolean = !applies() || (prep.canStart && !VoltResumeStart.isRestoring())

    /** The plan is still being worked out: neither a start nor a failure to tell yet. */
    @JvmStatic
    fun isWorking(): Boolean = applies() && prep.working

    @JvmStatic
    fun state(): PrepState = if (applies()) prep.state else PrepState.Idle

    private fun onRouteBuilt() {
        if (!applies()) {
            pendingVariant = null
            prep.reset()
            notifyListeners()
            return
        }
        VoltAutoStops.dropDriverChargersOffRoute()
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
        trace.routeBuilt(corridor?.lengthKm)
        if (corridor == null) {
            prep.reset()
            notifyListeners()
            return
        }
        val autoNow = VoltAutoStops.ahead().map { TripKey.place(it.mLat, it.mLon) }
        // Built for another trip than the one being prepared: nothing expected before applies to it.
        val waiting = expected.takeIf { stillAsked(prep.state.generation) }
        if (waiting != null && prep.state is PrepState.Finalizing && autoNow == waiting) {
            expected = null
            check(prep.state.generation, corridor)
            return
        }
        val gen = prep.state.generation
        if (waiting?.isEmpty() == true && autoNow.isEmpty() && prep.stopsCleared(gen)) {
            // The older plan's stops are off the route: this route, without stops, is the trip. Its alternatives are
            // read again from it and its figures settled, never left from the route through the old chargers.
            expected = null
            (batteryInput(finishKey()) as? BatteryInput.Use)?.let {
                VoltRouteAlternatives.refresh(appContext!!, gen, it.socPercent, prep.configured, excluded, true)
            }
            settleWithoutStops(gen)
            notifyListeners()
            return
        }
        expected = null
        // Selecting it builds again through the same callback: plan that one, not this one.
        if (selectPicked()) return
        if (!VoltResumedStops.waits && VoltTripVariants.optionsChanged(autoNow)) return apply(appContext!!, emptyList())
        start(corridor, autoNow.isNotEmpty())
    }

    private fun selectPicked(): Boolean {
        val (trip, variant) = pendingVariant ?: return false
        pendingVariant = null
        val asked = appContext?.let(VoltTripInputs::asked)
        // Already the route built: the router has nothing to announce, this one is planned.
        if (VoltRouteAlternatives.offered().getOrNull(variant)?.active == true) return false
        return asked?.sameTripAs(trip) == true && Framework.nativeSelectRouteVariant(variant)
    }

    private var repairedFor: ChargePlan? = null
    private var strippedFor: Int? = null

    /**
     * The route through the chargers was not built. Never a stalled screen: the stops are put back once from a clean
     * slate (a leftover point on top of a new one makes the core cancel), then the trip is reported unreachable and
     * the route shown without VoltNav's stops. Missing maps are left to the maps sheet, which builds again or, when
     * the driver does without them, comes back through [VoltStopChecks.withoutMaps].
     */
    private fun onRouteFailed(resultCode: Int) {
        if (!applies() || Framework.nativeIsRouteBuilding()) return
        pendingVariant = null
        if (resultCode == ResultCodes.NEED_MORE_MAPS) return
        val ctx = appContext ?: return
        // Another trip failed before anything was prepared for it: the older one's chargers are not for its route.
        val stale = prep.key != null && !stillAsked(prep.state.generation)
        val finalizing = (prep.state as? PrepState.Finalizing).takeUnless { stale }
        if (finalizing == null) {
            // A routing option changed under a ready plan (« éviter les péages », campaign 6 C6): its chargers may be
            // out of reach on the new roads. Once, the route is built again without VoltNav's stops and planned anew.
            val gen = prep.state.generation
            if (VoltAutoStops.ahead().isEmpty() || strippedFor == gen) {
                if (stale) forgetStale()
                return trace.timeline.failed()
            }
            strippedFor = gen
            Log.w(TAG, "Route through the chargers failed after an option change (result $resultCode): planning again")
            expected = null
            apply(ctx, emptyList())
            return
        }
        val gen = finalizing.generation
        expected = null
        Log.w(TAG, "Route through the chargers failed (result $resultCode)")
        if (repairedFor !== finalizing.plan) {
            repairedFor = finalizing.plan
            apply(ctx, finalizing.plan.stops)
            return
        }
        leaveOutOrGiveUp(gen, finalizing.plan)
    }

    internal fun leaveOutOrGiveUp(gen: Int, plan: ChargePlan) {
        if (!VoltStopReplace.refused(gen, plan) && !VoltStopChecks.leaveOut(gen, plan)) giveUp(gen)
    }

    /** No charger left to try: the trip is told unreachable and its route shown without VoltNav's stops. */
    internal fun giveUp(gen: Int) {
        prep.buildFailed(gen)
        trace.timeline.failed()
        notifyListeners()
        appContext?.let { apply(it, emptyList()) }
    }

    private fun forgetStale() {
        expected = null
        prep.reset()
        notifyListeners()
    }

    /** The driver gave a level, chose to simulate a full battery, or changed a planning input without a rebuild. */
    @JvmStatic
    fun onInputsChanged() {
        if (!applies()) return
        val corridor = planCorridor ?: Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
        if (corridor == null) return
        start(corridor, VoltAutoStops.ahead().isNotEmpty())
    }

    /** The driver changed their prices or how they charge: an electric trip is planned again, any other one priced. */
    internal fun onPricesChanged() = if (applies()) onInputsChanged() else notifyListeners()

    /** « Simuler un départ batterie pleine »: for this destination only. */
    @JvmStatic
    fun assumeFullBattery() {
        assumeFullFor = finishKey()
        onInputsChanged()
    }

    /** The planning was closed or the guidance ended: the same trip asked again later is a new one. */
    internal fun forgetTrip(routeToo: Boolean = true) {
        assumeFullFor = null
        pendingVariant = null
        VoltResumedStops.settled()
        VoltDeparture.forget()
        VoltTripQuestions.forget()
        if (routeToo) VoltPreferredRoute.forget()
        VoltEconomyRoute.forget()
    }

    @JvmStatic
    fun isAssumingFull(): Boolean = assumeFullFor != null && assumeFullFor == finishKey()

    internal fun finishKey(): String? =
        Framework.nativeGetRoutePoints().lastOrNull()?.let { TripKey.place(it.mLat, it.mLon) }

    /**
     * « Resume my trip »: the driver's choices for this destination come back (chargers replaced or taken off), and
     * VoltNav's stops still ahead are checked from the current position instead of a fresh plan.
     */
    @JvmStatic
    fun resumeFrom(snapshot: TripSnapshot) {
        appContext?.let { VoltDriverChoices.keep(it, snapshot) }
        VoltRouteAlternatives.forget()
        VoltResumedStops.start(snapshot)
        VoltTripQuestions.leaveOut()
    }

    private fun start(corridor: RouteCorridor, hasAutoStops: Boolean) {
        val ctx = appContext ?: return
        val asked = VoltTripInputs.asked(ctx) ?: return
        val finish = asked.finish
        val from = Framework.nativeGetRoutePoints().firstOrNull()?.let { it.mLat to it.mLon }
        if (VoltDriverChoices.forDestination(ctx, finish, from)) {
            VoltStopReplace.forget()
            VoltResumedStops.forget()
            VoltRouteAlternatives.forget()
            VoltRouteChoice.clear()
            if (assumeFullFor != finish) assumeFullFor = null
        }
        val battery = VoltResumedStops.onRoute(corridor) { batteryInput(finish) }
        val key = VoltTripInputs.keyFor(ctx, asked, battery, corridor)
        val current = prep.state
        val settled = settledOn(current, corridor, hasAutoStops)
        if (key == prep.key && settled) {
            notifyListeners()
            return
        }
        val gen = prep.request(key)
        // Same trip, level and choice on another route: routes already built keep their checked figures.
        options.reset(gen, VoltPreferredRoute.keyOf(key))
        firstCharger = null
        planCorridor = corridor
        // Weather at the time of passage from the departure on; forecasts arrive in the background and serve the next
        // estimates.
        VoltVehicle.setDeparture(VoltDeparture.atMs())
        VoltWeather.refresh(ctx, corridor)
        val vehicle = VoltVehicle.planningProfile()
        planProfile = vehicle
        val kwh = VoltVehicle.planningEstimator().routeKwh(corridor.segments)
        val reaches = (battery as? BatteryInput.Use)?.let {
            it.socPercent - kwh / vehicle.usableCapacityKwh * 100 >= key.prefs.arrivalMinSocPercent
        }
        prep.routeBuilt(gen, battery, reaches)
        notifyListeners()
        if (battery !is BatteryInput.Use) return
        // The route is there; the charges wait for the charger list (planned by [VoltTripStations] once it is).
        if (!prep.stationsFor(gen, VoltRouteCharging.data.state)) {
            notifyListeners()
            return
        }
        val resumed = VoltResumedStops.take(key)
        if (resumed != null && hasAutoStops) {
            checkResumed(gen, corridor, battery.socPercent, resumed)
            return
        }
        // A route through VoltNav's stops is not the trip's choice of routes: its variants all go by those chargers.
        VoltRouteAlternatives.refresh(ctx, gen, battery.socPercent, prep.configured, excluded, !hasAutoStops)
        plan(gen, corridor, battery.socPercent, prep.prefs)
    }

    /** The current result already answers for this route: as planned, and, without stops, the route planned. */
    private fun settledOn(current: PrepState, corridor: RouteCorridor, hasAutoStops: Boolean): Boolean {
        // Without stops, the route built must also be the one planned: another variant is planned on its own.
        val planned = planCorridor?.lengthKm ?: corridor.lengthKm
        val same = hasAutoStops || TripPreparation.sameRoute(planned, corridor.lengthKm)
        return same && (current as? PrepState.Ready)?.let { onRouteAsPlanned(it.plan?.stops.orEmpty(), hasAutoStops) }
            ?: (current is PrepState.Unreachable && !hasAutoStops)
    }

    /**
     * The resumed trip's stops, found on the route rebuilt through them from the current position, are checked leg
     * by leg like a fresh plan's; only a check that fails plans again (with the driver's choices kept).
     */
    private fun checkResumed(gen: Int, corridor: RouteCorridor, soc: Double, snapshot: TripSnapshot) {
        val prefs = VoltChargeTariffs.plannerPrefs(appContext ?: return, prep.prefs)
        val driveS = corridor.segments.sumOf { if (it.speedKmh > 0) it.lengthKm / it.speedKmh * S_PER_H else 0.0 }
        worker.execute {
            val plan = ResumedStops.plan(snapshot, VoltRouteCharging.stationsAlong(corridor), driveS)
                ?.let { VoltMealBreak.resumed(it, snapshot, corridor, prefs) }
            main.post {
                if (!stillAsked(gen)) return@post
                if (plan == null) {
                    Log.i(TAG, "Resumed stops not all on the route: planning again")
                    plan(gen, corridor, soc, prep.prefs)
                    return@post
                }
                Log.i(TAG, "Resumed trip: checking its ${plan.stops.size} stops from here")
                lastPlan = plan
                lastCheck = null
                if (prep.planned(gen, plan, accepted = true)) check(gen, corridor)
                notifyListeners()
            }
        }
    }

    private fun plan(gen: Int, corridor: RouteCorridor, soc: Double, prefs: PlannerPreferences) {
        planCorridor = corridor
        val vehicle = profileOfPlan()
        val estimator = VoltVehicle.planningEstimator()
        val ctx = appContext ?: return
        val left = excluded.toSet()
        val refused = prep.refused
        val ends = Framework.nativeGetRoutePoints().let { p ->
            (p.first().mLat to p.first().mLon) to (p.last().mLat to p.last().mLon)
        }
        val guessed = VoltRouteCharging.stationsAlong(corridor)
        val access = VoltStationAccess.ask(guessed)
        val pinned = VoltDriverChoices.pinnedAhead(ctx, guessed.map { it.station.id }.toSet())
        val priced = VoltChargeTariffs.plannerPrefs(ctx, prefs).copy(pinnedStationIds = pinned)
        worker.execute {
            beforePlanning()
            val t0 = SystemClock.elapsedRealtime()
            val asked = VoltStationAccess.applied(guessed, access)
            val planner = EVRoutePlanner(vehicle, estimator)
            fun planWith(candidates: List<StationOnRoute>): Pair<ChargePlan, List<String>> {
                // A station the router found no way to is never picked by itself; kept only if the trip needs it.
                val reachable = StationAccess.reachable(candidates, pinned)
                val all = reachable.filterNot { it.station.id in left }
                val stations = VoltChargeAvailability.mark(all)
                // A report can be wrong: never let it make the trip impossible.
                val first = planner.plan(corridor.segments, soc, stations, priced)
                    .takeIf { it.feasible || stations == all }
                    ?: planner.plan(corridor.segments, soc, all, priced)
                val chosen = ExclusionRescue.choose(first, left, refused) { never ->
                    planner.plan(corridor.segments, soc, reachable.filterNot { it.station.id in never }, priced)
                }
                if (chosen.first.feasible || reachable.size == candidates.size) return chosen
                val unchecked = candidates.filterNot { it.station.id in left }
                return ExclusionRescue.choose(
                    planner.plan(corridor.segments, soc, unchecked, priced),
                    left,
                    refused,
                ) { never ->
                    planner.plan(corridor.segments, soc, candidates.filterNot { it.station.id in never }, priced)
                }
            }
            // The stops actually chosen are checked too, then planned again with the answers.
            val (along, settled) = StationAccess.settle(
                asked,
                planWith(asked),
                stopsOf = { (p, _) -> p.stops.map { it.stationOnRoute } },
                ask = VoltStationAccess::checked,
                plan = ::planWith,
            )
            val (plan, released) = settled
            val stations = VoltChargeAvailability.mark(
                StationAccess.reachable(along, pinned).filterNot { it.station.id in left },
            )
            val t1 = SystemClock.elapsedRealtime()
            val toConfirm = plan.stops.count { it.stationOnRoute.accessToConfirm }
            Log.i(TAG, "access of the plan: ${plan.stops.size} stops, $toConfirm to confirm")
            trace.planned(t1 - t0, plan)
            val why = ChargeChoiceExplainer.explain(planner, corridor.segments, soc, stations, priced, plan)
            val rescue = if (plan.feasible) null else VoltTripInputs.firstCharger(corridor, soc, ends, refused.alone)
            main.post {
                // A late answer: the trip changed, or was closed, while this one was worked out.
                if (!stillAsked(gen)) return@post
                if (released.isNotEmpty()) VoltDriverChoices.release(ctx, released)
                reasons = why
                firstCharger = rescue
                onPlanned(gen, plan)
            }
        }
    }

    /** No plan from this level: a fast charger near the departure the car can still reach, to go there first. */
    @Volatile
    var firstCharger: FirstCharger.Choice? = null
        private set

    /** « Recharger d'abord à … »: the charger becomes the driver's own stop, and the trip is planned through it. */
    @JvmStatic
    fun goViaFirstCharger(context: Context) {
        val choice = firstCharger ?: return
        firstCharger = null
        val s = choice.station
        val name = ChargerNames.readable(s) ?: context.getString(R.string.volt_charger_generic_name)
        VoltAutoStops.addDriverCharger(s.lat, s.lon)
        Framework.nativeAddRoutePoint(name, s.network.orEmpty(), RouteMarkType.Intermediate, false, s.lat, s.lon, true)
        RoutingController.get().checkAndBuildRoute()
    }

    /** Why these chargers, for the trip panel: compared with the fastest plan and the preferred networks only. */
    @Volatile
    var reasons: List<ChoiceReason> = emptyList()
        private set

    /** [gen] was worked out for what the route points say now ([TripPreparation.answers]). */
    internal fun stillAsked(gen: Int): Boolean = prep.answers(gen, appContext?.let(VoltTripInputs::asked))

    private fun onPlanned(gen: Int, plan: ChargePlan) {
        if (plan.pinnedDropped) {
            Log.i(
                TAG,
                "No plan through the pinned chargers ${choices.pinned}: planned without them",
            )
        }
        if (!plan.feasible && VoltStopReplace.revert(gen)) return
        lastPlan = plan
        lastCheck = null
        val needsRoute = prep.planned(gen, plan)
        val ctx = appContext ?: return
        when {
            needsRoute -> apply(ctx, plan.stops)

            // The charges of a resumed trip stay where they were planned: without them it is only worse.
            !plan.feasible && VoltResumedStops.checking -> trace.ready(plan, null)

            VoltAutoStops.ahead().isNotEmpty() -> {
                // Nothing to charge any more (a higher level), or no plan at all: an older plan's stops must not stay
                // on the route nor in the panel. Take them off and rebuild once.
                if (plan.feasible) {
                    trace.ready(plan, null)
                    prep.clearingStops(gen)
                }
                apply(ctx, emptyList())
            }

            else -> {
                trace.ready(plan, null)
                if (plan.feasible) settleWithoutStops(gen)
            }
        }
        notifyListeners()
    }

    private fun check(gen: Int, corridor: RouteCorridor) {
        val plan = lastPlan ?: return
        val points = stopPoints(plan.stops)
        val battery = (batteryInput(finishKey()) as? BatteryInput.Use)?.socPercent
        if (battery == null) {
            // The level went away: plan again from this route.
            start(corridor, true)
            return
        }
        // A stop could not be put on the route: counted like a route refused, or it would go on for ever.
        if (points == null) return leaveOutOrGiveUp(gen, plan)
        // Where geometry cannot place a stop (a loop), the planner's own position is used rather than nothing.
        val placed = corridor.kmOfStops(points.map { it.mLat to it.mLon })
        if (placed != null && VoltStopChecks.badDetours(gen, corridor, plan, placed)) return
        val km = placed
            ?: plan.stops.map { it.stationOnRoute.routeKm }.also { Log.w(TAG, "Stops not placed on the route") }
        val profile = profileOfPlan()
        // The driver's own stops and the chargers they chose (« Remplacer ») are never taken off.
        val isDriverStop = VoltDriverChoices.keptStops()
        val useful = StopPruning.prune(
            corridor.segments,
            km,
            plan.stops,
            battery,
            profile,
            VoltVehicle.planningEstimator(),
            prep.prefs,
            isDriverStop,
        )
        val pruned = VoltResumedStops.spared(useful, plan.stops, prep.prefs)
        if (pruned.changed && prep.canPrune(gen)) {
            // A stop the final route does not need (route through it shorter than the one it was planned on): taken
            // off and the route built again, never shown as a 0 % charge. The driver's own stops stay.
            val lighter = StopPruning.planWithout(plan, pruned, prep.prefs)
            Log.i(TAG, "Route check: ${pruned.removed.size} stops bring no useful charge, removing them")
            if (prep.pruned(gen, lighter)) {
                lastPlan = lighter
                lastCheck = null
                notifyListeners()
                appContext?.let { apply(it, lighter.stops) }
                return
            }
        }
        val result = PlanCheck.run(
            corridor.segments,
            km,
            pruned.onRouteOf(plan.stops),
            battery,
            profile,
            VoltVehicle.planningEstimator(),
            prep.prefs,
        )
        lastCheck = result
        val other = TripPreparation.onOtherRoad(planCorridor?.lengthKm, plan, corridor.lengthKm)
        if (prep.checked(gen, result, other, VoltResumedStops.checking)) {
            Log.i(TAG, "Route check short by ${result.shortfallPercent} points (other road: $other), planning again")
            plan(gen, planCorridor.takeUnless { other } ?: corridor, battery, prep.prefs)
        } else {
            trace.ready(plan, result)
            settle(gen, result, isDriverStop)
        }
        notifyListeners()
    }

    /** The trip is ready on the route as built, without charging: its option is settled from a check of that route. */
    private fun settleWithoutStops(gen: Int) {
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return
        val battery = (batteryInput(finishKey()) as? BatteryInput.Use)?.socPercent ?: return
        val planned = planCorridor
        val check = PlanCheck.run(
            corridor.segments,
            emptyList(),
            emptyList(),
            battery,
            profileOfPlan(),
            VoltVehicle.planningEstimator(),
            prep.prefs,
        )
        lastCheck = check
        val same = planned == null || TripPreparation.sameRoute(planned.lengthKm, corridor.lengthKm)
        if (prep.settledWithoutStops(gen, check, same)) {
            // Planned on another road, or short of the margins on this one: never « no charging stop » next to
            // « Not reachable ». The built route is planned again (its alternatives were read when it was built).
            Log.i(TAG, "Route without stops planned again: ${corridor.lengthKm.roundToInt()} km, ${check.legs.last()}")
            plan(gen, corridor, battery, prep.prefs)
            return
        }
        if (prep.state is PrepState.Ready) settle(gen, check) { false }.also { trace.timeline.planReady(0, true) }
    }

    /**
     * The active route's [TripOption] from the route the router really built and its leg-by-leg [check]: driving
     * time, distance and tolls from the router, charges from the check, energy priced as the cost line prices it.
     */
    private fun settle(gen: Int, check: PlanCheckResult, isDriverStop: (ChargeStop) -> Boolean) {
        val ctx = appContext ?: return
        val summary = Framework.nativeGetRouteSummary() ?: return
        val (distM, timeS, tollM) = Triple(summary[0], summary[1], summary[2])
        if (!(distM > 0 && timeS > 0)) return
        val tolledKm = tollM.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)
        val facts = RouteFacts(distM / M_PER_KM, timeS, tolledKm)
        val profile = profileOfPlan()
        val tariffs = TariffDefaults.filled(VoltGarage.selected(ctx)?.tariffs ?: EnergyTariffs())
        val pricing = VoltChargeTariffs.pricing(VoltGarage.selected(ctx))
        val stops = check.legs.mapNotNull { leg ->
            val stop = leg.stop ?: return@mapNotNull null
            val stored = leg.chargedPoints / 100 * profile.usableCapacityKwh
            pricing.stop(stop.stationOnRoute.station, stored, leg.chargeTimeS)
        }
        val start = check.legs.first().socStart / 100 * profile.usableCapacityKwh
        val energy = RouteCostQuote.electric(check.legs.sumOf { it.kwh }, start, stops, tariffs, facts).energy
        val toll = when {
            tolledKm == null -> TollInfo.Unknown
            tolledKm > 0 -> TollInfo.Tolled(tolledKm)
            else -> TollInfo.None
        }
        val option = TripOption.checked(
            TripOptionId(gen, VoltRouteAlternatives.activeVariant()),
            check,
            timeS,
            facts.distanceKm,
            energy,
            toll,
            isDriverStop,
            prep.configured,
        )
        options.settle(option)
        VoltTripVariants.considerPreferred()
    }

    /** Exactly the plan's stops on the route: a stop taken off (« Retirer ») means planning and checking again. */
    private fun onRouteAsPlanned(stops: List<ChargeStop>, hasAutoStops: Boolean): Boolean {
        if (hasAutoStops != stops.isNotEmpty() || stopPoints(stops) == null) return false
        return Framework.nativeGetRoutePoints().count { !it.mIsPassed && VoltAutoStops.isChargingStop(it) } ==
            stops.size
    }

    /**
     * The route point of each planned stop: VoltNav's own, or a driver's stop at the same charger (« Recharger
     * d'abord à … »), which is then where the car charges. Null when a stop is missing from the route.
     */
    private fun stopPoints(stops: List<ChargeStop>): List<RouteMarkData>? {
        val candidates = VoltAutoStops.ahead() + VoltAutoStops.userStops().filterNot { it.mIsPassed }
        return stops.map { s ->
            val st = s.stationOnRoute.station
            candidates.firstOrNull { VoltAutoStops.near(it.mLat, it.mLon, st.lat, st.lon) } ?: return null
        }
    }

    /** Plans [gen] again from the plan's route, with the choices as they are now ([VoltStopReplace.revert]). */
    internal fun planAgain(gen: Int): Boolean {
        val base = planCorridor ?: return false
        val soc = (batteryInput(finishKey()) as? BatteryInput.Use)?.socPercent ?: return false
        plan(gen, base, soc, prep.prefs)
        return true
    }

    internal fun batteryInput(finish: String?): BatteryInput {
        val t = VoltVehicle.snapshot()
        // A resumed trip plans with the level its card announced (one decision, N2), until a newer reading.
        VoltTripResume.heldLevel(finish, t.battery, t.usable)?.let { return it }
        return BatteryInput.choose(t.battery, t.usable, assumeFull = finish != null && finish == assumeFullFor)
    }

    /** Replaces VoltNav's stops still ahead by [stops], keeping the driver's, with one rebuild. */
    private fun apply(ctx: Context, stops: List<ChargeStop>) {
        val controller = RoutingController.get()
        VoltAutoStops.ahead().map { it.mIntermediateIndex }.sortedDescending()
            .forEach { Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, it) }
        val gen = prep.state.generation
        val objects = stops.map { stopObject(ctx, it) }
        // Never two points at one place: the core cancels such a build and nothing would follow. A charger that is
        // already the driver's own stop is charged at there, and stays theirs; any other clash leaves it out.
        val drivers = VoltAutoStops.userStops().map { it.mLat to it.mLon }
        val entries = stops.zip(objects)
            .filterNot { (_, o) -> drivers.any { (lat, lon) -> VoltAutoStops.near(lat, lon, o.lat, o.lon) } }
            .map { (s, o) -> Triple(o.lat, o.lon, VoltAutoStops.Entry(s.stationOnRoute.station.id, s, gen)) }
        VoltAutoStops.replaceAll(prep.key, entries)
        VoltAutoStops.setDriverCharges(
            stops.zip(objects)
                .filter { (_, o) -> drivers.any { (lat, lon) -> VoltAutoStops.near(lat, lon, o.lat, o.lon) } }
                .map { (s, o) -> Triple(o.lat, o.lon, VoltAutoStops.Entry(s.stationOnRoute.station.id, s, gen)) },
        )
        val taken = Framework.nativeGetRoutePoints().map { it.mLat to it.mLon }.toMutableList()
        val placed = stops.zip(objects).filter { (stop, obj) ->
            val free = taken.none { (lat, lon) -> VoltAutoStops.near(lat, lon, obj.lat, obj.lon) }
            val atDriverStop = drivers.any { (lat, lon) -> VoltAutoStops.near(lat, lon, obj.lat, obj.lon) }
            if (free) {
                taken += obj.lat to obj.lon
            } else if (!atDriverStop) {
                // The route check then sees a stop missing and plans again, without this charger.
                Log.w(TAG, "Charging stop ${obj.title} is on another route point: left out")
                choices.exclude(stop.stationOnRoute.station.id)
            }
            free
        }
        val added = VoltStopOrder.addCharges(placed, planCorridor.takeIf { drivers.isNotEmpty() })
        if (added < placed.size) Log.w(TAG, "Only $added of ${placed.size} charging stops fit on the route")
        expected = Framework.nativeGetRoutePoints().filter { VoltAutoStops.isAuto(it) && !it.mIsPassed }
            .map { TripKey.place(it.mLat, it.mLon) }
        trace.finalRequested(placed.size)
        controller.checkAndBuildRoute()
    }

    /**
     * Takes one of VoltNav's charging stops off the route (timeline « Retirer ») and checks the trip again: the
     * charger is not proposed again for this destination.
     */
    @JvmStatic
    fun removeStop(point: RouteMarkData) {
        VoltAutoStops.entry(point)?.let { choices.exclude(it.stationId) }
        appContext?.let { VoltDriverChoices.changed(it) }
        RoutingController.get().removeStop(RouteMarkType.Intermediate, point.mIntermediateIndex)
        VoltTripResume.onTripChanged()
    }

    /**
     * The driver picked [choice] for the stop at [replacedId]: only that stop changes when
     * [StopReplacement.Choice.keepsOthers], else the stops after it are the new plan's. The route is built through
     * them and checked as usual; the old charger is not proposed again for this destination. False when the plan
     * changed meanwhile.
     */
    @JvmStatic
    fun replaceStop(replacedId: String, choice: StopReplacement.Choice): Boolean {
        val ctx = appContext ?: return false
        val gen = prep.state.generation
        if (!stillAsked(gen) || !prep.replaced(gen, choice.plan)) return false
        choices.replaced(replacedId, choice.station.station.id)
        VoltDriverChoices.changed(ctx)
        VoltStopReplace.replacing(gen, replacedId, choice.station.station.id)
        Log.i(TAG, "Stop $replacedId replaced by ${choice.station.station.id}, others kept: ${choice.keepsOthers}")
        lastPlan = choice.plan
        lastCheck = null
        notifyListeners()
        apply(ctx, choice.plan.stops)
        VoltTripResume.onTripChanged()
        return true
    }

    /**
     * The driver picked another way to charge ([plan], the smart planner): its chargers become their choice, those it
     * does without are not proposed again for this destination, and the route is built through it and checked as
     * usual. False when the trip changed meanwhile.
     */
    internal fun usePlan(plan: ChargePlan): Boolean {
        val ctx = appContext ?: return false
        val gen = prep.state.generation
        val finish = finishKey() ?: return false
        if (!stillAsked(gen) || !prep.replaced(gen, plan)) return false
        val used = plan.stops.map { it.stationOnRoute.station.id }
        val before = lastPlan?.stops.orEmpty().map { it.stationOnRoute.station.id }
        VoltDriverChoices.restore(ctx, finish, used, ((excluded + before) - used.toSet()).toList())
        Log.i(TAG, "Another way to charge: $used instead of $before")
        lastPlan = plan
        lastCheck = null
        notifyListeners()
        apply(ctx, plan.stops)
        VoltTripResume.onTripChanged()
        return true
    }

    /** Above this power a station is a fast (DC) one. */
    private const val M_PER_KM = 1000.0
    private const val S_PER_H = 3600.0
}
