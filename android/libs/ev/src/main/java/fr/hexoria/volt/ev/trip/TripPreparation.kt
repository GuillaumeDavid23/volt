package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.StationData
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Everything a charging plan depends on: two requests with equal keys give the same plan, any difference makes
 * the previous plan obsolete. Places are rounded (about 10 m for the destination and stops, 300 m for the start,
 * so GPS jitter while the driver reads the plan does not restart it).
 */
data class TripKey(
    val start: String,
    val finish: String,
    val userStops: List<String>,
    val vehicleId: String?,
    val usableKwh: Double,
    /** Whole percent, null while the level is unknown. */
    val socPercent: Int?,
    val socOrigin: DataOrigin?,
    /** Road type, avoid options and routing profile, as the app spells them. */
    val routing: String,
    /** Index of the alternative the driver chose, 0 for the main route. */
    val variant: Int,
    val prefs: PlannerPreferences,
    val stationsVersion: String?,
) {
    val request get() = TripRequest(start, finish, userStops, vehicleId, routing)

    /**
     * The trip of [older], asked again further on: the car moved, its estimated level went down with it or the charger
     * list is newer, but the driver changed nothing.
     */
    fun furtherOn(older: TripKey): Boolean {
        val sameLevel = socPercent == older.socPercent || (socPercent != null && socOrigin == DataOrigin.ESTIMATED)
        return sameLevel && older == copy(
            start = older.start,
            socPercent = older.socPercent,
            socOrigin = older.socOrigin,
            variant = older.variant,
            stationsVersion = older.stationsVersion,
            prefs = prefs.copy(startErrorPercent = older.prefs.startErrorPercent),
        )
    }

    companion object {
        @JvmStatic
        fun place(lat: Double, lon: Double): String = String.format(Locale.ROOT, "%.4f,%.4f", lat, lon)

        @JvmStatic
        fun startPlace(lat: Double, lon: Double): String = String.format(Locale.ROOT, "%.2f,%.3f", lat, lon)
    }
}

/** What the driver asks for: from where, through which stops of theirs, to where, in what, on which roads. */
data class TripRequest(
    val start: String,
    val finish: String,
    val userStops: List<String>,
    val vehicleId: String?,
    val routing: String,
) {
    /** The same trip, wherever the position is now: a fix moves between two answers of the router. */
    fun sameTripAs(other: TripRequest): Boolean = copy(start = other.start) == other
}

/** Where the departure level comes from, or what to ask the driver. */
sealed interface BatteryInput {
    /** A level the plan may use. [assumedFull] when the driver chose to simulate a full battery. */
    data class Use(val socPercent: Double, val origin: DataOrigin, val assumedFull: Boolean = false) : BatteryInput

    /** No usable level: ask before planning, the picker set to [prefill] (last known level, even old) if any. */
    data class Ask(val prefill: Double?, val prefillOrigin: DataOrigin?) : BatteryInput

    companion object {
        /**
         * A fresh, allowed reading (validated OBD2, recent manual entry, or the estimate that follows it) is used as
         * is, unless a charge nobody confirmed may have raised it. Otherwise the driver is asked; a full
         * battery is only assumed when they chose to simulate it, and that choice is never stored as a reading.
         */
        @JvmStatic
        fun choose(battery: BatteryState?, usable: Boolean, assumeFull: Boolean): BatteryInput = when {
            battery != null && usable && !battery.toConfirm -> Use(battery.socPercent, battery.origin)
            assumeFull -> Use(FULL, DataOrigin.MANUAL, assumedFull = true)
            else -> Ask(battery?.socPercent, battery?.origin)
        }

        const val FULL = 100.0
    }
}

/** What the trip preparation shows and allows, one state at a time. */
sealed interface PrepState {
    val generation: Int

    /** Not an electric car trip being prepared. */
    data object Idle : PrepState {
        override val generation = 0
    }

    /** The router computes the route without charging stops. */
    data class Routing(override val generation: Int) : PrepState

    /** The route is known, the departure level is not: nothing is planned until the driver gives it. */
    data class NeedsBattery(override val generation: Int, val prefill: Double?) : PrepState

    /**
     * The route and the level are known, the charger list is still loading ([StationData.Loading]): the trip is not
     * energy-checked yet. Planning starts by itself once the list is there ([TripPreparation.stationsChanged]).
     */
    data class WaitingForStations(override val generation: Int) : PrepState

    /** Looking for the chargers. The route alone may not reach the destination: no alert is shown meanwhile. */
    data class Planning(override val generation: Int, val chargingNeeded: Boolean) : PrepState

    /** The router computes the route through the chosen chargers. */
    data class Finalizing(override val generation: Int, val plan: ChargePlan) : PrepState

    /** The final result: the only state in which the trip can start. */
    data class Ready(override val generation: Int, val plan: ChargePlan?, val check: PlanCheckResult?) : PrepState

    /** No plan reaches the destination with this level, these chargers and this route. */
    data class Unreachable(override val generation: Int, val reason: Reason) : PrepState

    enum class Reason { NO_FEASIBLE_PLAN, STATIONS_UNAVAILABLE, STATIONS_ERROR, ROUTE_CHECK_FAILED, ROUTE_FAILED }
}

/**
 * The single preparation cycle of an electric trip: route, departure level, chargers, route through them, check.
 *
 * Every request gets a new generation; a result of an older generation is dropped, so an answer computed for a
 * trip that changed meanwhile (destination, level, vehicle, options) is never applied. The route through the
 * chargers is checked leg by leg; when it misses the margins, the plan is made again with margins raised by the
 * shortfall, at most [MAX_RETRIES] times, then the trip is reported unreachable rather than shown as feasible.
 */
class TripPreparation {
    var state: PrepState = PrepState.Idle
        private set

    var key: TripKey? = null
        private set

    /** Margins of the current attempt: the user's, raised after a failed route check. */
    var prefs: PlannerPreferences = PlannerPreferences()
        private set

    /** The driver's preferences of the current request (reserves, choice), never the raised margins of [prefs]. */
    val configured: PlannerPreferences get() = key?.prefs ?: prefs

    private var generation = 0
    private var retries = 0

    /** Road detour checks of the current request that left chargers out ([detourReplanned]). */
    private var detourPasses = 0

    /** Chargers of the current request left out because the route through them could not be built. */
    private var unreachablePasses = 0

    /** Routes through chargers the router refused, for the trip asked whatever the level: never proposed again. */
    var refused = RefusedRoutes()
        private set

    /** Generation in which useless stops were taken off: its next check settles rather than re-adding them. */
    private var prunedIn: Int? = null

    /** Generation whose plan needs no stop while an older plan's stops are being taken off the route. */
    private var clearingIn: Int? = null

    /** A final answer: ready, or unreachable (the driver may still drive, warned). */
    val canStart: Boolean get() = state is PrepState.Ready || state is PrepState.Idle || state is PrepState.Unreachable

    /** Something is still being worked out by itself: neither a plan to start on nor a failure to tell. */
    val working: Boolean
        get() = state is PrepState.Routing || state is PrepState.Planning || state is PrepState.Finalizing

    /** A new trip or a change of any input: everything before is obsolete. */
    fun request(newKey: TripKey): Int {
        // The same request asked again (a route without its chargers, a newer charger list) keeps its count of chargers
        // left out: it always ends.
        val again = key?.let { it.request == newKey.request && it.socPercent == newKey.socPercent } == true
        if (!again) unreachablePasses = 0
        if (key?.request != newKey.request) refused = RefusedRoutes()
        generation++
        key = newKey
        prefs = newKey.prefs
        retries = 0
        detourPasses = 0
        prunedIn = null
        clearingIn = null
        otherRouteIn = null
        state = PrepState.Routing(generation)
        return generation
    }

    /** Leaves electric preparation (walking route, guidance started, planning closed). */
    fun reset() {
        generation++
        key = null
        state = PrepState.Idle
    }

    fun isCurrent(gen: Int) = gen == generation && state !is PrepState.Idle

    /**
     * An answer worked out for [gen] is still the answer to [asked], what the route points say now. The generation only
     * changes once the router built the new trip: until then an answer for the old one must not touch the new points,
     * nor the driver's choices.
     */
    fun answers(gen: Int, asked: TripRequest?): Boolean = isCurrent(gen) && asked != null && key?.request == asked

    /**
     * The route without charging stops is built. [reachesAlone] tells whether the battery covers it with its
     * margin; when it does not, the screens say a charge is needed while chargers are searched.
     */
    fun routeBuilt(gen: Int, battery: BatteryInput, reachesAlone: Boolean?): PrepState {
        if (!isCurrent(gen)) return state
        state = when (battery) {
            is BatteryInput.Ask -> PrepState.NeedsBattery(gen, battery.prefill)
            is BatteryInput.Use -> PrepState.Planning(gen, reachesAlone == false)
        }
        return state
    }

    /**
     * The level is known and planning needs the charger list. True when [data] is available: plan now. Otherwise the
     * request waits for the list while it loads, or ends unreachable (not energy-checked) when there is none or it
     * failed, and the screens say which.
     */
    fun stationsFor(gen: Int, data: StationData): Boolean {
        if (!isCurrent(gen)) return false
        if (data is StationData.Available) return true
        state = heldFor(gen, data)
        return false
    }

    /**
     * The charger list changed. True when the current request was held for it and must now be planned: the caller
     * starts the cycle again on the route already built. A request that already planned is left alone.
     */
    fun stationsChanged(data: StationData): Boolean {
        val held = state is PrepState.WaitingForStations ||
            (state as? PrepState.Unreachable)?.reason in STATION_REASONS
        if (!held) return false
        if (data is StationData.Available) return true
        state = heldFor(state.generation, data)
        return false
    }

    private fun heldFor(gen: Int, data: StationData): PrepState = when (data) {
        is StationData.Error -> PrepState.Unreachable(gen, PrepState.Reason.STATIONS_ERROR)
        is StationData.Unavailable -> PrepState.Unreachable(gen, PrepState.Reason.STATIONS_UNAVAILABLE)
        else -> PrepState.WaitingForStations(gen)
    }

    /**
     * The planner answered. True when the router must now build the route through the chargers.
     *
     * @param accepted the driver has said yes to these stops. They were chosen with the doubt on the level counted: it
     * is not held against them again, which leaves them that much to lose on the way.
     */
    fun planned(gen: Int, plan: ChargePlan, accepted: Boolean = false): Boolean {
        if (!isCurrent(gen)) return false
        if (accepted) prefs = prefs.copy(startErrorPercent = 0.0)
        // The route check must judge the first leg with the margin the plan was made with.
        if (plan.lowFirstLeg) {
            prefs = prefs.copy(
                firstLegMinSocPercent = plan.stops.firstOrNull()?.arrivalSocPercent?.coerceAtMost(
                    prefs.stationMinSocPercent,
                ),
            )
        }
        // Same for an arrival kept at the charger margin once a last short top-up was dropped (Hesdin).
        relax(plan)
        state = when {
            !plan.feasible -> PrepState.Unreachable(gen, PrepState.Reason.NO_FEASIBLE_PLAN)
            plan.stops.isEmpty() -> PrepState.Ready(gen, plan, null)
            else -> PrepState.Finalizing(gen, plan)
        }
        return state is PrepState.Finalizing
    }

    private fun relax(plan: ChargePlan) {
        plan.relaxedArrivalPercent?.let {
            prefs = prefs.copy(arrivalMinSocPercent = minOf(prefs.arrivalMinSocPercent, it))
        }
    }

    /**
     * The plan of [gen] needs no stop but stops of an older plan (a lower departure level) are still on the route: the
     * router builds it again without them. Its route must then be settled from that new build ([stopsCleared]),
     * never left with the figures, cards and geometry of the route through the old chargers (Amiens 30 → 50 %).
     */
    fun clearingStops(gen: Int) {
        val ready = state as? PrepState.Ready
        if (isCurrent(gen) && ready?.plan?.stops?.isEmpty() == true) clearingIn = gen
    }

    /** The route is built again after [clearingStops]: true, once, when that request is still the current one. */
    fun stopsCleared(gen: Int): Boolean {
        val cleared = clearingIn == gen && isCurrent(gen) && (state as? PrepState.Ready)?.plan?.stops?.isEmpty() == true
        if (clearingIn == gen) clearingIn = null
        return cleared
    }

    /**
     * The driver replaced one charger of the ready plan; [plan] is the trip with the new charger ([StopReplacement]).
     * The router then builds through it and the usual check follows, in this same request. False when the request
     * is not the current one or not ready.
     */
    fun replaced(gen: Int, plan: ChargePlan): Boolean {
        if (!isCurrent(gen) || state !is PrepState.Ready) return false
        retries = 0
        prunedIn = null
        state = PrepState.Finalizing(gen, plan)
        return true
    }

    /**
     * The road detours of the route through the chargers may be checked (true). Every new plan of a request is checked,
     * not only the first: a charger chosen in place of a bad one can be on the other carriageway too (Amiens to Annecy,
     * summer: Relais de Creux Moreau on the A6, 0.4 km estimated, 77 km driven), and a check that never sees it makes
     * the route check raise every margin instead. At most [MAX_DETOUR_PASSES] replans per request, so it always ends.
     */
    fun detourCheckAllowed(gen: Int): Boolean = isCurrent(gen) && detourPasses < MAX_DETOUR_PASSES

    /** Chargers with a long road detour were left out of [gen]: one more detour pass used. */
    fun detourReplanned(gen: Int) {
        if (isCurrent(gen)) detourPasses++
    }

    /** The route through the chargers showed a bad charger (long road detour): back to planning, same request. */
    fun replanning(gen: Int) {
        if (isCurrent(gen) && state is PrepState.Finalizing) state = PrepState.Planning(gen, chargingNeeded = true)
    }

    /**
     * The check of the route through the chargers found VoltNav stops that bring no useful energy: [plan] is the plan
     * without them, and the router must build again (true). At most once per request: taking a stop off can make the
     * router go back to the longer route the stop was planned for, and putting it back would loop.
     */
    fun pruned(gen: Int, plan: ChargePlan): Boolean {
        if (!isCurrent(gen) || state !is PrepState.Finalizing || prunedIn == gen) return false
        prunedIn = gen
        relax(plan)
        state = PrepState.Finalizing(gen, plan)
        return true
    }

    /** Useless stops may still be taken off in this request. */
    fun canPrune(gen: Int): Boolean = isCurrent(gen) && prunedIn != gen

    /**
     * The route through the chargers is built and checked. Returns true when a new plan must be made: with the raised
     * margins now in [prefs], or first, when [otherRoute] says the route built is not the road the plan was made on
     * ([onOtherRoad]), with the same margins on the route built. Stops the driver has [accepted] are not changed for a
     * point or two of margin.
     */
    fun checked(gen: Int, check: PlanCheckResult, otherRoute: Boolean = false, accepted: Boolean = false): Boolean {
        val finalizing = state as? PrepState.Finalizing
        if (!isCurrent(gen) || finalizing == null) return false
        if (holds(check) || (accepted && keepsAccepted(check))) {
            state = PrepState.Ready(gen, finalizing.plan, check)
            return false
        }
        prefs = prefs.copy(startErrorPercent = configured.startErrorPercent)
        if (otherRoute && otherRouteIn != gen) {
            // D7: the route through the chargers is not the road the plan was made on (Royan without motorways:
            // 10 km shorter but hungrier). Planned again on the road really built, once, before raising any margin.
            otherRouteIn = gen
            state = PrepState.Planning(gen, chargingNeeded = true)
            return true
        }
        if (prunedIn == gen && check.feasible) {
            // Short of the margins but above the floor once useless stops were removed: shown as tight (the screens
            // show the low arrival) rather than planning the stop again and rebuilding the same useless one.
            state = PrepState.Ready(gen, finalizing.plan, check)
            return false
        }
        return retryOrFinish(gen, finalizing.plan, check)
    }

    /**
     * Short of the margins: a new plan with margins raised by the shortfall (true), at most [MAX_RETRIES] times;
     * then usable when above the hard floor (the screens show the low arrivals), unreachable otherwise.
     */
    private fun retryOrFinish(gen: Int, plan: ChargePlan, check: PlanCheckResult): Boolean {
        if (retries < MAX_RETRIES) {
            retries++
            prefs = prefs.raisedFor(check)
            state = PrepState.Planning(gen, chargingNeeded = true)
            return true
        }
        state = if (check.feasible) {
            PrepState.Ready(gen, plan, check)
        } else {
            PrepState.Unreachable(gen, PrepState.Reason.ROUTE_CHECK_FAILED)
        }
        return false
    }

    /**
     * Not a plan made again meanwhile. Still above the hard floor with every doubt counted, and the levels shown are
     * those of the check.
     */
    private fun keepsAccepted(check: PlanCheckResult) =
        retries == 0 && check.feasible && check.shortfallPercent <= ACCEPTED_SHORTFALL_PERCENT

    /** Request whose plan without stops was found made on another route than the one built. */
    private var otherRouteIn: Int? = null

    /**
     * The trip is ready without charging stops and [check] is the leg-by-leg check of the route really built. The
     * plan must have been made on that route ([sameRoute]): when the router built another one (Amiens 30 %, candidate
     * 3: plan on the 52 km route, route rebuilt on the 59 km one, « aucune recharge, 6 % » next to « Not reachable »),
     * it is planned again on the built route, once. A check short of the margins is handled like the check of a
     * route through chargers ([checked]): planned again with raised margins, never shown as « no charging stop ».
     * Returns true when a new plan must be made on the built route; false when the state is final ([state] Ready
     * with this check, or Unreachable) or the request is not the current one.
     */
    fun settledWithoutStops(gen: Int, check: PlanCheckResult, sameRoute: Boolean): Boolean {
        val ready = state as? PrepState.Ready
        if (!isCurrent(gen) || ready == null || ready.plan?.stops?.isEmpty() != true) return false
        val plan = ready.plan
        if (!sameRoute && otherRouteIn != gen) {
            otherRouteIn = gen
            state = PrepState.Planning(gen, chargingNeeded = false)
            return true
        }
        if (holds(check)) {
            state = PrepState.Ready(gen, plan, check)
            return false
        }
        return retryOrFinish(gen, plan, check)
    }

    /**
     * The router could not build the route through the chargers of [gen], even from a clean slate. True when one
     * charger may be left out and the trip planned again ([UnreachableStop]), at most [MAX_UNREACHABLE_PASSES] times
     * per request: the state goes back to planning. False when the request is not the current one, is not waiting
     * for that route, or has used its passes: then [buildFailed] gives the final answer.
     */
    fun leaveOutUnreachable(gen: Int): Boolean {
        val finalizing = state as? PrepState.Finalizing
        if (!isCurrent(gen) || finalizing == null) return false
        refused = refused.plus(finalizing.plan)
        if (unreachablePasses >= MAX_UNREACHABLE_PASSES) return false
        unreachablePasses++
        state = PrepState.Planning(gen, chargingNeeded = true)
        return true
    }

    /** The router could not build the route through the chargers: a final answer, never a stalled screen. */
    fun buildFailed(gen: Int): PrepState {
        if (state !is PrepState.Finalizing) return state
        return finish(gen, PrepState.Unreachable(gen, PrepState.Reason.ROUTE_FAILED))
    }

    private fun finish(gen: Int, s: PrepState): PrepState {
        if (isCurrent(gen)) state = s
        return state
    }

    companion object {
        const val MAX_RETRIES = 2

        /** Replans of one request after leaving out chargers with a long road detour ([detourCheckAllowed]). */
        const val MAX_DETOUR_PASSES = 5

        /** Replans of one request after leaving out a charger the router could not reach ([leaveOutUnreachable]). */
        const val MAX_UNREACHABLE_PASSES = 3

        /**
         * A route check short of the margins by at most this many points (rounding between the planner's whole
         * percents and the check's exact levels) keeps the plan, instead of raising every margin by at least 2
         * points. Only while the plan stays feasible: a prudent arrival under the hard floor is never tolerated
         * (Amiens to Annecy, winter, 100 %: 0.06 point short with a prudent arrival at the 5 % floor is planned again).
         */
        const val SHORTFALL_TOLERANCE_PERCENT = 0.5

        /**
         * What the same stops may lose between the driver's yes and the route built through them: the cabin to
         * warm again, a fresher forecast, the level read again. For one point, other stops took their place 20 s later.
         */
        const val ACCEPTED_SHORTFALL_PERCENT = 2.0

        /** The check keeps the plan: comfortable, or short by a rounding only while above the hard floor. */
        @JvmStatic
        fun holds(check: PlanCheckResult): Boolean =
            check.feasible && (check.comfortable || check.shortfallPercent <= SHORTFALL_TOLERANCE_PERCENT)

        private val STATION_REASONS = setOf(PrepState.Reason.STATIONS_UNAVAILABLE, PrepState.Reason.STATIONS_ERROR)

        /** Two routes of the same request differing by less than this are the same road (a rebuild, rounding). */
        private const val SAME_ROUTE_KM = 0.5
        private const val SAME_ROUTE_SHARE = 0.01

        /** A route through the stops that differs from the planned road plus its detours by more than this. */
        private const val OTHER_ROAD_KM = 2.0
        private const val OTHER_ROAD_SHARE = 0.02

        /**
         * The route through the stops of [plan], [builtKm] long, follows the road of [plannedKm] (null: unknown) the
         * plan was made on, its stops' estimated detours aside. True when the router took another road to reach them
         * (D7).
         */
        @JvmStatic
        fun onOtherRoad(plannedKm: Double?, plan: ChargePlan, builtKm: Double): Boolean {
            if (plannedKm == null) return false
            val detoursKm = plan.stops.sumOf { it.stationOnRoute.detourKm }
            return abs(builtKm - plannedKm - detoursKm) > max(OTHER_ROAD_KM, plannedKm * OTHER_ROAD_SHARE)
        }

        /**
         * A plan made on a route of [plannedKm] applies to the route built, [builtKm] long. Alternatives of one trip
         * differ by kilometres (Amiens: 52 and 59 km); a rebuild of the same road by metres.
         */

        @JvmStatic
        fun sameRoute(plannedKm: Double, builtKm: Double): Boolean =
            abs(plannedKm - builtKm) <= max(SAME_ROUTE_KM, plannedKm * SAME_ROUTE_SHARE)
    }
}
