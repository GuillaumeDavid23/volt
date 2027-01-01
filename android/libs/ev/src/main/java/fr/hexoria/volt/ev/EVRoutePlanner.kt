package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.charge.ChargerHours
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.PassingTimes
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.tables.RemoteNumber
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealBreak
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.MealWish
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

data class PlannerPreferences(
    /** Battery wanted at the destination. */
    val arrivalMinSocPercent: Double = 15.0,
    /** Safety margin when arriving at a charger. */
    val stationMinSocPercent: Double = 10.0,
    /**
     * Margin when arriving at the first charger, if lower than [stationMinSocPercent]. Only set when the trip is
     * impossible otherwise (a low battery at departure): reaching a nearby charger then beats no guidance at all.
     */
    val firstLegMinSocPercent: Double? = null,
    /** Never plan to charge above this: the curve is very slow past it. */
    val maxChargeSocPercent: Double = 90.0,
    val minStationPowerKw: Double = 40.0,
    /** Networks, subscriptions, price and detour limits, strategy: all weighed as perceived time. */
    val choice: ChargeChoicePrefs = ChargeChoicePrefs(),
    /** Prices of the stops; null leaves money out of the choice (prices unknown everywhere). */
    val pricing: ChargePricing? = null,
    /** Departure time as minutes of the day, for prices by hour; null prices every stop at its cheapest hour. */
    val departureMinuteOfDay: Int? = null,
    /** Day of departure, 1 Monday to 7 Sunday; with the minute, the hours of the chargers are read when passing. */
    val departureWeekday: Int? = null,
    /** Plug-in, payment, walking back to the car: real time, counted in the trip duration. */
    val stopOverheadS: Double = RemoteSettings.current.number(RemoteNumber.STOP_OVERHEAD_S),
    /**
     * Perceived cost of one more stop, used to choose between plans but never added to the trip duration: a driver
     * prefers four stops to five even when five are about ten minutes faster (Rural start to Royan, e-208: +11 min).
     */
    val extraStopPenaltyS: Double = RemoteSettings.current.number(RemoteNumber.EXTRA_STOP_PENALTY_S),
    val detourSpeedKmh: Double = 50.0,
    /**
     * Chargers the driver chose to replace one of the plan's (« Remplacer »): a driver's choice, so every later plan
     * of the trip (another level, a start moved to the current position, a retry with raised margins) stops there
     * while they are ahead on the route (campaign 5, N3: a replan from the position went back to Lidl). Never
     * dropped by the pruning. When no plan reaches the destination through them, the plan is made without them and
     * says so ([ChargePlan.pinnedDropped]).
     */
    val pinnedStationIds: Set<String> = emptySet(),
    /**
     * Points added to the uncertainty floor when the route check found the plan short (see [reservePercent]); raised
     * together with the two minimums above, so a raise always bites, whichever of them applies.
     */
    val marginRaisePercent: Double = 0.0,
    /**
     * [arrivalMinSocPercent] is a strict reserve ([ChargeChoicePrefs.strictReserve]): a last top-up is never
     * dropped.
     */
    val strictArrivalReserve: Boolean = false,
    /**
     * The driver's answer, for this trip, to a short last charge only the destination reserve asks for
     * ([ChargePlan.topUp]); null: skipped or kept as [TopUpChoice.skipped] says.
     */
    val keepLastTopUp: Boolean? = null,
    /**
     * What the driver wants to eat during a charge ([MealBreak]), no kind when nothing, and the chains they like to
     * charge by; needs [food].
     */
    val meal: MealWish = MealWish(),
    /** Places to eat next to the chargers, added when planning like [pricing]. */
    val food: ChargerFood? = null,
    /**
     * How far the level of the start may be off, in points ([BatteryState.errorPoints], 0 when the car says it):
     * kept on top until the first charge, where the level is read again. 6 % announced within 2 points may be 4.
     */
    val startErrorPercent: Double = 0.0,
) {
    /** The place of a chain the driver likes next to [station], nearest first; [at]: unless known closed then. */
    fun likedPlace(station: ChargingStation, at: LocalTime? = null): FoodPlace? {
        if (meal.brands.isEmpty()) return null
        return food?.near(station.id)?.filter { it.name in meal.brands && (at == null || it.isOpen(at) != false) }
            ?.minByOrNull { it.metres }
    }

    internal fun isByBrand(station: ChargingStation, at: LocalTime? = null): Boolean = likedPlace(station, at) != null

    /** When the car leaves; null when unknown: the hours of the chargers are then left out of the choice. */
    val departure: LocalTime? get() = departureWeekday?.let { d -> departureMinuteOfDay?.let { LocalTime(d, it) } }

    /**
     * Level to keep on arriving at a charger or at the destination, for a leg whose energy may be off by
     * [uncertaintyPercent] points (the model's spread: [EnergyConsumptionEstimator.planningMarginKwh], 0 for the
     * legacy engine). ONE prudence mechanism (Royan 96 %, candidate 2): legs are counted at their central energy, and
     * the margin is the larger of the usual minimum and the spread above a hard floor, never their sum. Counting the
     * prudent energy AND the full minimum stacked both margins: 5 stops instead of 4 on the same winter trip.
     */
    fun reservePercent(base: Double, uncertaintyPercent: Double): Double =
        max(base, UNCERTAINTY_FLOOR_PERCENT + marginRaisePercent + uncertaintyPercent.coerceAtLeast(0.0))

    /**
     * [reservePercent] of one leg. On the way from the start to the first charge ([first]) the level itself may be
     * off too. Not where only a thin margin reaches a charger ([firstLegMinSocPercent]): going there still beats no
     * guidance at all.
     */
    fun legReservePercent(base: Double, uncertaintyPercent: Double, first: Boolean): Double {
        val doubt = if (first && firstLegMinSocPercent == null) startErrorPercent else 0.0
        return reservePercent(base, uncertaintyPercent + doubt)
    }

    /** The same choices from the level of [battery], in whole points: a few more metres must not ask again. */
    fun startingFrom(battery: BatteryState?): PlannerPreferences =
        copy(startErrorPercent = ceil(battery?.errorPoints ?: 0.0))

    /** The same choices for what is left of the trip from [at] on. */
    fun leavingAt(at: LocalTime?): PlannerPreferences =
        if (at == null) this else copy(departureWeekday = at.weekday, departureMinuteOfDay = at.minute)

    /**
     * Margins raised after a route check found the plan short by [shortfallPercent] points: the two minimums and the
     * uncertainty floor together, so the raise bites whichever applies. The one rule for the shown route
     * ([fr.hexoria.volt.ev.trip.TripPreparation]) and the route cards ([fr.hexoria.volt.ev.trip.RouteValidation]).
     */
    fun raisedBy(shortfallPercent: Double): PlannerPreferences {
        val raise = shortfallPercent.coerceAtLeast(1.0) + 1.0
        return copy(
            stationMinSocPercent = stationMinSocPercent + raise,
            arrivalMinSocPercent = arrivalMinSocPercent + raise,
            marginRaisePercent = marginRaisePercent + raise,
        )
    }

    /**
     * Margins raised after a route check ([check]) fell short, D3 of the planner audit: only the margin that fell
     * short, to what that leg needed plus the shortfall and a point, never above [MAX_RAISED_MARGIN_PERCENT]. A short
     * last leg no longer raises every charger margin (+19 then +40 points on Annecy), nor a short charger leg the
     * destination reserve. Without the detail (older results), as [raisedBy].
     */
    fun raisedFor(check: PlanCheckResult): PlannerPreferences {
        val f = check.shortfalls
        if (!f.known) return raisedBy(check.shortfallPercent)
        fun up(base: Double, need: Double, short: Double): Double = if (short <= 0) {
            base
        } else {
            max(base, minOf(MAX_RAISED_MARGIN_PERCENT, max(base, need) + short.coerceAtLeast(1.0) + 1.0))
        }
        val firstLeg = firstLegMinSocPercent
        return copy(
            stationMinSocPercent = up(stationMinSocPercent, f.stopNeedPercent, f.stopPercent),
            firstLegMinSocPercent = if (f.firstLeg && firstLeg != null) {
                up(firstLeg, f.stopNeedPercent, f.stopPercent)
            } else {
                firstLeg
            },
            arrivalMinSocPercent = up(arrivalMinSocPercent, f.arrivalNeedPercent, f.arrivalPercent),
        )
    }

    companion object {
        /** A raised margin never goes past this: beyond it the plan is shown as tight, or the trip unreachable. */
        const val MAX_RAISED_MARGIN_PERCENT = 30.0

        /** Level left in the prudent case (central minus spread): the route check's hard floor. */
        const val UNCERTAINTY_FLOOR_PERCENT = 5.0

        /**
         * Preferences of a vehicle's [choice]: its reserve at the destination (VoltNav's 15 % when not set) and whether
         * it is strict. The margin at a charger never exceeds the destination one.
         */
        @JvmStatic
        fun of(choice: ChargeChoicePrefs): PlannerPreferences {
            val usual = PlannerPreferences(choice = choice, strictArrivalReserve = choice.strictReserve)
            val base = if (PowerClass.NORMAL in choice.powers) {
                usual.copy(minStationPowerKw = ChargeChoicePrefs.NORMAL_MIN_KW)
            } else {
                usual
            }
            val reserve = choice.arrivalReservePercent ?: return base
            return base.copy(
                arrivalMinSocPercent = reserve,
                stationMinSocPercent = minOf(base.stationMinSocPercent, reserve),
            )
        }
    }
}

data class ChargeStop(
    val stationOnRoute: StationOnRoute,
    val arrivalSocPercent: Double,
    val departureSocPercent: Double,
    /** Real time at the charger: the charge curve plus plugging in ([PlannerPreferences.stopOverheadS]). */
    val chargeTimeS: Double,
    /** Null when the planner had no pricing. */
    val price: ChargePricing.Price? = null,
    /**
     * Perceived seconds this stop added to the planner's objective only: [PlannerPreferences.extraStopPenaltyS],
     * network, price and detour preferences, and money as time. Never part of a duration or an arrival time.
     */
    val penaltyS: Double = 0.0,
    /** When the car gets there, for the declared hours of the charger; null when the departure time is unknown. */
    val arrivalAt: LocalTime? = null,
    /** The driver eats here while the car charges: [chargeTimeS] is then the longer of the two. */
    val meal: MealStop? = null,
    /** Points to add at least, for a stop the trip needs though it calls for next to nothing there. */
    val atLeastPoints: Double = 0.0,
) {
    /** Declared closed while the car would charge there; false when open, or when the hours are unknown. */
    val closedThen: Boolean
        get() = arrivalAt?.let { ChargerHours.isOpen(stationOnRoute.station.hours, it, chargeTimeS) } == false
}

/**
 * The two outcomes of a short last top-up [stop] [kmBeforeArrival] km before the destination: going on directly
 * arrives at [arrivalWithoutPercent] (under the destination reserve), keeping it costs [extraS] seconds (charge,
 * plugging in and detour) and arrives at [arrivalWithPercent]. [kept]: the plan shown is the one with the stop.
 * Not [optional]: going on directly would arrive under the margin kept at a charger. Said, never offered.
 */
data class TopUpChoice(
    val stop: ChargeStop,
    val kmBeforeArrival: Double,
    val extraS: Double,
    val arrivalWithPercent: Double,
    val arrivalWithoutPercent: Double,
    val kept: Boolean,
    val optional: Boolean = true,
) {
    companion object {
        /** Just before arriving, a last charge adding fewer points than this is for the reserve only. */
        const val MAX_POINTS = 5.0

        /** What a stop made for safety only adds: five to ten minutes on a fast charger. */
        const val SAFETY_POINTS = 10.0

        /** Further back the reserve rules (D5), but nobody stops for a point or two: below this it is no charge. */
        const val MAX_POINTS_FAR = PlanCheck.MIN_USEFUL_POINTS

        /** A dropped top-up this close to the destination lets the car arrive with the charger margin (Hesdin). */
        const val NEAR_ARRIVAL_KM = 5.0

        /** A last charge of [points] this far from arriving is skipped unless the driver asks for it. */
        fun skipped(points: Double, kmBeforeArrival: Double): Boolean =
            points < if (kmBeforeArrival <= NEAR_ARRIVAL_KM) MAX_POINTS else MAX_POINTS_FAR
    }
}

/** What one planning run did, for the logs and the performance report. Times in milliseconds. */
data class PlannerMetrics(
    val candidates: Int = 0,
    val usable: Int = 0,
    val kept: Int = 0,
    val statesExplored: Int = 0,
    val edgesEvaluated: Int = 0,
    val chargeCurveCalls: Int = 0,
    val chargeCurveCacheHits: Int = 0,
    val profileMs: Long = 0,
    val searchMs: Long = 0,
)

data class ChargePlan(
    val feasible: Boolean,
    val stops: List<ChargeStop>,
    val arrivalSocPercent: Double,
    val driveTimeS: Double,
    val chargeTimeS: Double,
    val metrics: PlannerMetrics = PlannerMetrics(),
    /** The first charger is reached with less than the usual margin: only possible that way from this level. */
    val lowFirstLeg: Boolean = false,
    /** No plan reached the destination through the driver's pinned chargers: this one is made without them. */
    val pinnedDropped: Boolean = false,
    /**
     * The last short top-up was dropped ([EVRoutePlanner] « withoutLastTopUp »): the arrival is planned with this
     * margin (the charger one) instead of the destination one. The route check must judge it the same way, or it
     * raises the margins until a longer stop comes back two kilometres before arriving (Hesdin, 18/12).
     */
    val relaxedArrivalPercent: Double? = null,
    /**
     * A short last charge that the destination reserve alone asks for: skipped ([TopUpChoice.kept]
     * false, the arrival is then under the reserve) or kept by the driver. The two outcomes, for the driver to choose.
     */
    val topUp: TopUpChoice? = null,
    /** Meals the driver wished and no charge allows without a long detour. */
    val missedMeals: Set<Meal> = emptySet(),
) {
    /**
     * Real estimated trip time: driving, detours, charging from the curve and plugging in. The only duration to show,
     * compare between routes or use for an arrival time; it never contains a preference penalty.
     */
    val totalTimeS: Double get() = driveTimeS + chargeTimeS

    /** Perceived part of the objective (stop penalty, preferences, money as time): to choose plans, never shown. */
    val penaltyS: Double get() = stops.sumOf { it.penaltyS }

    /** What the search minimised: [totalTimeS] plus [penaltyS]. For choosing between plans and for the logs only. */
    val objectiveS: Double get() = totalTimeS + penaltyS

    /** Sum of the stop prices; unknown as soon as one stop's price is unknown or the plan had no pricing. */
    val chargeCost: Money
        get() = stops.fold(Money.ZERO) { sum, s -> sum + (s.price?.money ?: Money.unknown(PRICE_MISSING)) }

    companion object {
        const val PRICE_MISSING = "charging price"
    }
}

/**
 * Chooses charging stops minimising total trip time (driving + detours + charging + overhead), plus a small
 * perceived cost per stop so that fewer, longer stops win over many short ones of almost the same total time.
 *
 * Two figures, kept apart: the search minimises an objective (real time plus perceived penalties and money as time),
 * the plan reports the real time only ([ChargePlan.totalTimeS]); the penalties stay in [ChargePlan.penaltyS] and are
 * never added to a displayed duration or arrival.
 *
 * Dijkstra over states (stop, SoC in whole %). From a charger the car charges just enough to reach the next
 * chosen stop with its margin; since the next stop can be any later charger, "charge more here and skip one"
 * is explored too. A charger is only ever a stop where the car really charges: driving through one without
 * charging is the same as not stopping there. Arrival SoC is rounded down, so the plan is conservative.
 */
class EVRoutePlanner(internal val profile: VehicleProfile, private val estimator: EnergyConsumptionEstimator) {
    /**
     * A charger declared closed when the car would be there is left for another one. Declared hours can be wrong: when
     * the trip is impossible without it, or loses one the driver chose, it stays and [ChargeStop.closedThen] says so.
     */
    fun plan(
        route: List<RouteSegment>,
        startSocPercent: Double,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences = PlannerPreferences(),
        conditions: TripConditions = TripConditions(),
    ): ChargePlan {
        val plan = planOpen(route, startSocPercent, candidates, prefs, conditions)
        return MealBreak.applied(plan, route, candidates, prefs) {
            planOpen(route, startSocPercent, candidates, it, conditions)
        }
    }

    private fun planOpen(
        route: List<RouteSegment>,
        startSocPercent: Double,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences,
        conditions: TripConditions,
    ): ChargePlan {
        var open = candidates
        var plan = planAmong(route, startSocPercent, open, prefs, conditions)
        fun timed(p: ChargePlan) = p.copy(stops = PassingTimes(route, p.stops, prefs).timed())
        if (prefs.departure == null || !plan.feasible) return plan
        plan = timed(plan)
        repeat(MAX_CLOSED_PASSES) {
            val times = PassingTimes(route, plan.stops, prefs)
            val shut = plan.stops.filter { it.closedThen }.map { it.stationOnRoute.station.id } - prefs.pinnedStationIds
            if (shut.isEmpty()) return plan
            // The others closed at about that time too: they would only come back one after the other.
            open = open.filter {
                it.station.id in prefs.pinnedStationIds || (it.station.id !in shut && !times.closed(it))
            }
            val next = planAmong(route, startSocPercent, open, prefs, conditions)
            if (!next.feasible || next.pinnedDropped != plan.pinnedDropped) return plan
            plan = timed(next)
        }
        return plan
    }

    private fun planAmong(
        route: List<RouteSegment>,
        startSocPercent: Double,
        candidates: List<StationOnRoute>,
        prefs: PlannerPreferences,
        conditions: TripConditions,
    ): ChargePlan {
        val t0 = System.nanoTime()
        val routeProfile = RouteProfile(route, estimator, conditions)
        val usable = candidates
            .filter { it.station.powerForKw(profile) >= prefs.minStationPowerKw }
            .filter { it.station.availability != Availability.OUT_OF_SERVICE }
            .filter { it.routeKm in 0.0..routeProfile.lengthKm }

        // A charger to confirm (ChargerDoubt) only when the confirmed ones do not make the trip, or when chosen. The
        // same for a kind of charge the driver does not want.
        fun chosen(s: StationOnRoute) = s.station.id in prefs.pinnedStationIds
        val sure = usable.filter { !it.station.toConfirm || chosen(it) }
        val wanted = sure.filter { prefs.choice.wants(it.station, profile) || chosen(it) }
        for (among in listOf(wanted, sure).distinctBy { it.size }.filter { it.size < usable.size }) {
            val plan = planUsable(routeProfile, startSocPercent, candidates.size, among, prefs, conditions, t0)
            if (plan.feasible && !plan.pinnedDropped) return plan
        }
        return planUsable(routeProfile, startSocPercent, candidates.size, usable, prefs, conditions, t0)
    }

    @Suppress("LongParameterList") // the parts of planAmong, which this ends
    private fun planUsable(
        routeProfile: RouteProfile,
        startSocPercent: Double,
        candidateCount: Int,
        usable: List<StationOnRoute>,
        prefs: PlannerPreferences,
        conditions: TripConditions,
        t0: Long,
    ): ChargePlan {
        val stations = prune(usable, prefs)
        val t1 = System.nanoTime()
        val startSoc = floor(startSocPercent).toInt().coerceIn(0, 100)
        var (search, plan) = runSearch(routeProfile, stations, prefs, conditions, startSoc)
        if (!plan.feasible && stations.any { it.station.id in prefs.pinnedStationIds }) {
            // The driver's chargers cannot be kept: a plan without them, said so, rather than no trip at all.
            val free = prefs.copy(pinnedStationIds = emptySet())
            val (s, p) = runSearch(routeProfile, prune(usable, free), free, conditions, startSoc)
            if (p.feasible) {
                search = s
                plan = p.copy(pinnedDropped = true)
            }
        }
        plan = search.worthStopping(withoutLastTopUp(plan, routeProfile, startSoc.toDouble(), prefs))
        val t2 = System.nanoTime()
        return plan.copy(
            metrics = search.metrics.copy(
                candidates = candidateCount,
                usable = usable.size,
                kept = stations.size,
                profileMs = (t1 - t0) / NS_PER_MS,
                searchMs = (t2 - t1) / NS_PER_MS,
            ),
        )
    }

    /** One search, with a thin first-leg margin when nothing is reachable with the usual one. */
    private fun runSearch(
        route: RouteProfile,
        stations: List<StationOnRoute>,
        prefs: PlannerPreferences,
        conditions: TripConditions,
        startSoc: Int,
    ): Pair<Search, ChargePlan> {
        val search = Search(route, stations, prefs, conditions)
        val plan = search.run(startSoc)
        val thin = prefs.stationMinSocPercent <= LOW_FIRST_LEG && prefs.startErrorPercent <= 0
        if (plan.feasible || prefs.firstLegMinSocPercent != null || thin) {
            return search to plan
        }
        // Nothing reachable with the usual margin: try the nearest chargers with a thin one before giving up.
        val lowPrefs = prefs.copy(firstLegMinSocPercent = minOf(LOW_FIRST_LEG, prefs.stationMinSocPercent))
        val low = Search(route, stations, lowPrefs, conditions)
        val lowPlan = low.run(startSoc)
        return if (lowPlan.feasible) low to lowPlan.copy(lowFirstLeg = true) else search to plan
    }

    /**
     * A last stop that only adds a few points to keep the full arrival margin (Rural start to Abbeville from 20 %:
     * 15 to 16 % two kilometres before arriving) is not worth stopping: it is dropped when the car still arrives
     * with the margin required at a charger. The plan says both outcomes ([ChargePlan.topUp]) for the driver to
     * choose: skipped by default just before arriving, and further back when it only adds a point or two
     * ([TopUpChoice.skipped]); otherwise kept by default (Amiens to Beauvais at 40 %: 37 to 42 % 4 km
     * after leaving). A strict reserve always keeps it. Further back, a stop needed for the charger margin too is
     * explained the same way, without a choice.
     */
    private fun withoutLastTopUp(
        plan: ChargePlan,
        route: RouteProfile,
        startSoc: Double,
        prefs: PlannerPreferences,
    ): ChargePlan {
        val last = plan.stops.lastOrNull() ?: return plan
        if (last.stationOnRoute.station.id in prefs.pinnedStationIds) return plan
        if (prefs.strictArrivalReserve) return plan
        val near = route.lengthKm - last.stationOnRoute.routeKm <= TopUpChoice.NEAR_ARRIVAL_KM
        val points = last.departureSocPercent - last.arrivalSocPercent
        // Further back the detour and a longer way to go are charged too, for the same few points on arriving.
        if (points >= if (near) TopUpChoice.MAX_POINTS else TOP_UP_FAR_MAX_POINTS) return plan
        val previous = plan.stops.getOrNull(plan.stops.size - 2)
        val fromKm = previous?.stationOnRoute?.routeKm ?: 0.0
        val kwhPerKm = route.kwhAt(route.lengthKm) / route.lengthKm.coerceAtLeast(1.0)
        val detourKwh = (previous?.stationOnRoute?.detourKm ?: 0.0) * kwhPerKm / 2
        val kwh = route.kwhBetween(fromKm, route.lengthKm) + detourKwh
        val arrival = (previous?.departureSocPercent ?: startSoc) - kwh / profile.usableCapacityKwh * 100
        val spread = route.marginBetween(fromKm, route.lengthKm) / profile.usableCapacityKwh * 100
        val optional = arrival >= prefs.legReservePercent(prefs.stationMinSocPercent, spread, previous == null)
        if (!optional && near) return plan
        val detourS = last.stationOnRoute.detourS(prefs.detourSpeedKmh)
        val choice = TopUpChoice(
            stop = last,
            kmBeforeArrival = route.lengthKm - last.stationOnRoute.routeKm,
            extraS = last.chargeTimeS + detourS,
            arrivalWithPercent = plan.arrivalSocPercent,
            arrivalWithoutPercent = floor(arrival),
            kept = true,
            optional = optional,
        )
        val keep = prefs.keepLastTopUp ?: !TopUpChoice.skipped(points, choice.kmBeforeArrival)
        if (!optional || keep) return plan.copy(topUp = choice)
        return plan.copy(
            stops = plan.stops.dropLast(1),
            arrivalSocPercent = floor(arrival),
            driveTimeS = plan.driveTimeS - detourS,
            chargeTimeS = plan.chargeTimeS - last.chargeTimeS,
            // Judged the same way by the route check, or it raises the margins and brings back a longer stop.
            relaxedArrivalPercent = minOf(prefs.stationMinSocPercent, prefs.arrivalMinSocPercent),
            topUp = choice.copy(kept = false),
        )
    }

    /**
     * Drops chargers another one beats outright: within [PRUNE_WINDOW_KM] along the route, the best few by power
     * the car can really use, then by detour, are kept. A charger that is slower and further off the road than a
     * close neighbour can never make a better plan, so feasibility is not lost.
     */
    private fun prune(stations: List<StationOnRoute>, prefs: PlannerPreferences): List<StationOnRoute> {
        val peak = profile.dcCurve.peakKw
        fun usefulKw(s: StationOnRoute) = min(s.station.maxPowerKw, peak)
        fun rank(s: StationOnRoute) = when {
            prefs.choice.isAvoided(s.station.network) -> 2
            prefs.choice.isPreferred(s.station.network) -> 0
            else -> 1
        }
        fun knownPrice(s: StationOnRoute) = prefs.pricing?.knownEurPerKwh(s.station)
        return stations
            .groupBy { (it.routeKm / PRUNE_WINDOW_KM).toInt() }
            .values
            .flatMap { window ->
                val kept = window.sortedWith(
                    compareBy<StationOnRoute> { rank(it) }
                        .thenBy { it.farSide }
                        .thenByDescending { usefulKw(it) }
                        .thenBy { it.detourKm },
                ).take(PRUNE_KEEP)
                // The cheapest known price of the window competes too, even when a little slower.
                val cheapest = window.filter { knownPrice(it) != null }.minByOrNull { knownPrice(it)!! }
                val pinned = window.filter { it.station.id in prefs.pinnedStationIds && it !in kept }
                // So does the best one with a checked access, when faster ones are all to confirm.
                val checked = window.filter { it.access == AccessCheck.VERIFIED }
                    .minWithOrNull(compareBy<StationOnRoute> { rank(it) }.thenByDescending { usefulKw(it) })
                // And the best one next to a place the driver likes.
                val liked = window.filter { prefs.isByBrand(it.station) }
                    .minWithOrNull(compareBy<StationOnRoute> { rank(it) }.thenByDescending { usefulKw(it) })
                (kept + listOfNotNull(cheapest, checked, liked) + pinned).distinct()
            }
            .sortedBy { it.routeKm }
    }

    /** One planning run. Node 0 = start, 1..n = stations, n+1 = destination. */
    private inner class Search(
        val route: RouteProfile,
        val stations: List<StationOnRoute>,
        val prefs: PlannerPreferences,
        val conditions: TripConditions,
    ) {
        private val doubtful = StationAccess.doubtful(stations)

        /** Chargers next to a place the driver likes, not known closed at about that time. */
        private val byBrand = stations.filter {
            prefs.isByBrand(it.station, prefs.departure?.plusSeconds(route.secondsBetween(0.0, it.routeKm)))
        }.map { it.station.id }.toSet()
        private val nodeKm = listOf(0.0) + stations.map { it.routeKm } + route.lengthKm
        private val destination = nodeKm.size - 1
        private val best = HashMap<Long, Double>()
        private val parent = HashMap<Long, Long>()

        /** For each reached state: how the car charged at the node it came from. */
        private val chargeAtParent = HashMap<Long, Charge>()

        /** Lowest cumulative energy at or after each node: with regeneration, a later node can cost less. */
        private val suffixMinKwh = DoubleArray(nodeKm.size).also { min ->
            for (i in nodeKm.indices.reversed()) {
                val here = route.kwhAt(nodeKm[i])
                min[i] = if (i == nodeKm.lastIndex) here else min(here, min[i + 1])
            }
        }

        /** Nodes of the driver's pinned chargers: no leg may drive past one of them. */
        private val required = BooleanArray(nodeKm.size) {
            isStation(it) && stations[it - 1].station.id in prefs.pinnedStationIds
        }
        private val detourKwh = DoubleArray(nodeKm.size) { detourKwhOf(it) }
        private val detourMarginKwh = DoubleArray(nodeKm.size) { detourMarginOf(it) }
        private val chargeCache = HashMap<Long, Double>()
        var metrics = PlannerMetrics()
            private set
        private var explored = 0
        private var edges = 0
        private var curveCalls = 0
        private var cacheHits = 0

        fun run(startSoc: Int): ChargePlan {
            val queue = PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
            val start = key(0, startSoc)
            best[start] = 0.0
            queue.add(0.0 to start)
            var result: ChargePlan? = null
            while (result == null && queue.isNotEmpty()) {
                val (cost, state) = queue.poll()
                if (cost <= (best[state] ?: Double.MAX_VALUE)) {
                    explored++
                    if (node(state) == destination) result = build(state) else relax(state, cost, queue)
                }
            }
            metrics = PlannerMetrics(
                statesExplored = explored,
                edgesEvaluated = edges,
                chargeCurveCalls = curveCalls,
                chargeCurveCacheHits = cacheHits,
            )
            return result ?: ChargePlan(false, emptyList(), 0.0, route.totalSeconds, 0.0)
        }

        private fun relax(state: Long, cost: Double, queue: PriorityQueue<Pair<Double, Long>>) {
            val from = node(state)
            val soc = soc(state)
            // The most this node can leave with: its SoC, or the charge limit at a charger.
            val maxDeparture = if (from == 0) soc.toDouble() else maxOf(soc.toDouble(), prefs.maxChargeSocPercent)
            val fromKwh = route.kwhAt(nodeKm[from])
            val minReserve = minOf(prefs.stationMinSocPercent, prefs.arrivalMinSocPercent, firstLegReserve(from))
            // Stops where no later node can be reached: even the cheapest of them is beyond the battery.
            val last = (from + 1..destination).firstOrNull { next ->
                (suffixMinKwh[next] - fromKwh + detourKwh[from] / 2) / profile.usableCapacityKwh * 100 + minReserve >
                    maxDeparture
            }?.minus(1) ?: destination
            // A pinned charger ahead is the farthest this leg may go.
            val until = (from + 1..last).firstOrNull { required[it] } ?: last
            for (next in from + 1..until) {
                val edge = edge(from, soc, next) ?: continue
                edges++
                val nextState = key(next, edge.arrivalSoc)
                val nextCost = cost + edge.seconds
                if (edge.arrivalSoc >= 0 && nextCost < (best[nextState] ?: Double.MAX_VALUE)) {
                    best[nextState] = nextCost
                    parent[nextState] = state
                    chargeAtParent[nextState] = edge.charge
                    queue.add(nextCost to nextState)
                }
            }
        }

        /**
         * Drive [from] -> [to], charging at [from] if needed. Null when [to] is out of reach, or when [from] is a
         * charger the car would not charge at: that is the same plan as not stopping there.
         */
        private fun edge(from: Int, soc: Int, to: Int): Edge? {
            // Half of each detour is driven going in, half coming out.
            val legKwh = route.kwhBetween(nodeKm[from], nodeKm[to]) + (detourKwh[from] + detourKwh[to]) / 2
            val legPercent = legKwh / profile.usableCapacityKwh * 100
            val spreadKwh = route.marginBetween(nodeKm[from], nodeKm[to]) +
                (detourMarginKwh[from] + detourMarginKwh[to]) / 2
            val base = if (to == destination) prefs.arrivalMinSocPercent else firstLegReserve(from)
            val spread = spreadKwh / profile.usableCapacityKwh * 100
            val reserve = prefs.legReservePercent(base, spread, first = from == 0)
            val needed = ceil(legPercent + reserve)
            // At a pinned charger the car stops even when it needs nothing there for this leg.
            if (from != 0 && needed <= soc && !required[from]) return null
            if (needed > soc && (from == 0 || needed > prefs.maxChargeSocPercent)) return null
            val departure = maxOf(needed, soc.toDouble())
            val chargeS = if (from != 0) chargeSeconds(stations[from - 1], soc, departure.toInt()) else 0.0
            val price = if (from != 0) price(stations[from - 1], soc, departure, chargeS) else null
            val penalty = if (from != 0) {
                prefs.extraStopPenaltyS + choicePenalty(stations[from - 1], price) +
                    moneySeconds(price, departure - soc)
            } else {
                0.0
            }
            val driveS = route.secondsBetween(nodeKm[from], nodeKm[to]) + (detourS(from) + detourS(to)) / 2
            return Edge(
                floor(departure - legPercent).toInt(),
                driveS + chargeS + penalty,
                Charge(soc.toDouble(), departure, chargeS, price, penalty),
            )
        }

        /** Margin at a charger reached from [from]: thinner only on the first leg, when the plan allows it. */
        private fun firstLegReserve(from: Int): Double =
            if (from == 0) prefs.firstLegMinSocPercent ?: prefs.stationMinSocPercent else prefs.stationMinSocPercent

        /** Real time at a charger: the curve plus plugging in and paying. Penalties are kept apart. */
        private fun chargeSeconds(st: StationOnRoute, from: Int, to: Int): Double {
            val kw = min(st.station.powerForKw(profile), ceil(profile.dcCurve.usefulStationKw)).toInt()
            val cacheKey = (kw.toLong() shl 16) or (from.toLong() shl 8) or to.toLong()
            val cached = chargeCache[cacheKey]
            val curveS = if (cached != null) {
                cacheHits++
                cached
            } else {
                curveCalls++
                profile.dcCurve.chargeTimeS(from.toDouble(), to.toDouble(), profile.usableCapacityKwh, kw.toDouble())
                    .also { chargeCache[cacheKey] = it }
            }
            return curveS + prefs.stopOverheadS
        }

        private fun price(st: StationOnRoute, from: Int, to: Double, chargeS: Double): ChargePricing.Price? {
            val pricing = prefs.pricing ?: return null
            val storedKwh = (to - from) / 100 * profile.usableCapacityKwh
            val minute = prefs.departureMinuteOfDay?.let {
                ((it + route.secondsBetween(0.0, st.routeKm) / S_PER_MIN).toInt()) % MIN_PER_DAY
            }
            return pricing.price(st.station, storedKwh, chargeS - prefs.stopOverheadS, minute)
        }

        /**
         * Money as perceived time. An unknown price counts at [REFERENCE_EUR_PER_KWH], so it neither wins nor loses
         * against an average known one; only clearly cheaper or dearer known prices move the plan.
         */
        private fun moneySeconds(price: ChargePricing.Price?, chargedPercent: Double): Double {
            if (price == null) return 0.0
            val eur = (price.money as? Money.Known)?.eur
                ?: (
                    chargedPercent / 100 * profile.usableCapacityKwh / ChargeStopEnergy.DC_EFFICIENCY *
                        REFERENCE_EUR_PER_KWH
                    )
            return eur * prefs.choice.secondsPerEuroSaved
        }

        private fun choicePenalty(st: StationOnRoute, price: ChargePricing.Price?): Double = prefs.choice.penaltyS(
            st.station.network,
            price?.takeIf { it.known }?.eurPerKwh,
            st.detourS(prefs.detourSpeedKmh) / S_PER_MIN,
        ) + when {
            st.farSide -> FAR_SIDE_PENALTY_S
            st.station.id in doubtful -> DOUBTFUL_ACCESS_PENALTY_S
            else -> 0.0
        } + if (byBrand.isEmpty() || st.station.id in byBrand) 0.0 else ChargeChoicePrefs.NOT_PREFERRED_PENALTY_S

        private fun build(end: Long): ChargePlan {
            val stops = ArrayList<ChargeStop>()
            var detours = 0.0
            var state = end
            while (true) {
                val prev = parent[state] ?: break
                val charge = chargeAtParent.getValue(state)
                if (node(prev) > 0) {
                    stops.add(
                        ChargeStop(
                            stations[node(prev) - 1],
                            charge.arrivalSoc,
                            charge.departureSoc,
                            charge.seconds,
                            charge.price,
                            charge.penaltyS,
                        ),
                    )
                    detours += detourS(node(prev))
                }
                state = prev
            }
            stops.reverse()
            return ChargePlan(
                feasible = true,
                stops = stops,
                arrivalSocPercent = soc(end).toDouble(),
                driveTimeS = route.totalSeconds + detours,
                chargeTimeS = stops.sumOf { it.chargeTimeS },
            )
        }

        /**
         * A last charge of a point or two that cannot be skipped ([TopUpChoice.optional] false: on a long way the
         * estimate may be wrong by more than what is left) is only there for safety. Nobody would plug in for that,
         * and it would bring no safety: a few minutes more make it worth the stop.
         */
        fun worthStopping(plan: ChargePlan): ChargePlan {
            val last = plan.stops.lastOrNull()
            val topUp = plan.topUp?.takeIf { it.kept && !it.optional && last?.stationOnRoute == it.stop.stationOnRoute }
            if (last == null || topUp == null) return plan
            val from = last.arrivalSocPercent
            if (last.departureSocPercent - from >= TopUpChoice.MAX_POINTS) return plan
            val to = minOf(from + TopUpChoice.SAFETY_POINTS, maxOf(prefs.maxChargeSocPercent, last.departureSocPercent))
            val seconds = chargeSeconds(last.stationOnRoute, from.toInt(), to.toInt())
            val stop = last.copy(
                departureSocPercent = to,
                chargeTimeS = seconds,
                price = price(last.stationOnRoute, from.toInt(), to, seconds),
                atLeastPoints = to - from,
            )
            val arrival = plan.arrivalSocPercent + to - last.departureSocPercent
            return plan.copy(
                stops = plan.stops.dropLast(1) + stop,
                arrivalSocPercent = arrival,
                chargeTimeS = plan.chargeTimeS + seconds - last.chargeTimeS,
                topUp = topUp.copy(
                    stop = stop,
                    extraS = topUp.extraS + seconds - last.chargeTimeS,
                    arrivalWithPercent = arrival,
                ),
            )
        }

        private fun isStation(i: Int) = i in 1..stations.size

        private fun detourKwhOf(i: Int): Double {
            if (!isStation(i) || stations[i - 1].detourKm <= 0) return 0.0
            return estimator.segmentKwh(RouteSegment(stations[i - 1].detourKm, prefs.detourSpeedKmh), conditions)
        }

        private fun detourMarginOf(i: Int): Double {
            if (!isStation(i) || stations[i - 1].detourKm <= 0) return 0.0
            return estimator.planningMarginKwh(RouteSegment(stations[i - 1].detourKm, prefs.detourSpeedKmh), conditions)
        }

        private fun detourS(i: Int) = if (isStation(i)) stations[i - 1].detourS(prefs.detourSpeedKmh) else 0.0
    }

    private class Charge(
        val arrivalSoc: Double,
        val departureSoc: Double,
        val seconds: Double,
        val price: ChargePricing.Price?,
        val penaltyS: Double,
    )

    private class Edge(val arrivalSoc: Int, val seconds: Double, val charge: Charge)

    private fun key(node: Int, soc: Int): Long = (node.toLong() shl 8) or soc.coerceIn(0, 100).toLong()

    private fun node(state: Long) = (state shr 8).toInt()

    private fun soc(state: Long) = (state and 0xFF).toInt()

    private companion object {
        const val NS_PER_MS = 1_000_000L
        const val S_PER_MIN = 60.0
        const val MIN_PER_DAY = 24 * 60

        /** Thin margin at the first charger when the usual one makes the trip impossible; above the hard floor. */
        const val LOW_FIRST_LEG = 6.0

        /** Plans made again without the chargers closed when passing: the times move a little with each. */
        const val MAX_CLOSED_PASSES = 3

        /** Further back: above this the stop is a real charge, whose use nobody wonders about. */
        const val TOP_UP_FAR_MAX_POINTS = 15.0

        const val S_PER_HOUR = 3600.0

        /**
         * Perceived cost of a charger suspected on the other carriageway ([StationOnRoute.farSide]): one on the right
         * side wins unless it costs a quarter of an hour more, and the road check (D2) still measures the real detour.
         * A choice penalty only, never driving time.
         */
        const val FAR_SIDE_PENALTY_S = 900.0

        /**
         * Perceived cost of a charger whose road access is not checked, next to one that is ([StationAccess.doubtful]):
         * the checked one wins unless it costs ten minutes more. A choice penalty only, never driving time.
         */
        const val DOUBTFUL_ACCESS_PENALTY_S = 600.0

        /** Typical French fast-charging price per delivered kWh, standing in for an unknown price. */
        const val REFERENCE_EUR_PER_KWH = 0.55

        /** Chargers this close along the route compete for the same stop. */
        const val PRUNE_WINDOW_KM = 2.0

        /** Kept per window: a few, so a slightly worse detour can still win on the energy of the next leg. */
        const val PRUNE_KEEP = 3
    }
}

/**
 * Cumulative distance, central energy, energy spread ([EnergyConsumptionEstimator.planningMarginKwh]) and time along
 * the route, for fast queries between two km marks.
 */
internal class RouteProfile(
    segments: List<RouteSegment>,
    estimator: EnergyConsumptionEstimator,
    conditions: TripConditions,
) {
    private val km = DoubleArray(segments.size + 1)
    private val kwh = DoubleArray(segments.size + 1)
    private val margin = DoubleArray(segments.size + 1)
    private val seconds = DoubleArray(segments.size + 1)

    init {
        segments.forEachIndexed { i, s ->
            km[i + 1] = km[i] + s.lengthKm
            kwh[i + 1] = kwh[i] + estimator.segmentKwh(s, conditions)
            margin[i + 1] = margin[i] + estimator.planningMarginKwh(s, conditions)
            seconds[i + 1] = seconds[i] + s.lengthKm / s.speedKmh * 3600
        }
    }

    val lengthKm get() = km.last()
    val totalSeconds get() = seconds.last()

    fun kwhBetween(from: Double, to: Double) = at(kwh, to) - at(kwh, from)

    /** How far the energy between two marks may be off (one prudent share), kWh. */
    fun marginBetween(from: Double, to: Double) = at(margin, to) - at(margin, from)

    /** Energy used from the start to [km]. */
    fun kwhAt(km: Double) = at(kwh, km)

    fun secondsBetween(from: Double, to: Double) = at(seconds, to) - at(seconds, from)

    private fun at(values: DoubleArray, x: Double): Double {
        // Binary search: the planner calls this millions of times on long routes.
        val found = km.binarySearch(x)
        val i = if (found >= 0) found else -found - 1
        if (i <= 0) return values[0]
        if (i >= km.size) return values.last()
        val span = km[i] - km[i - 1]
        val t = if (span > 0) min((x - km[i - 1]) / span, 1.0) else 1.0
        return values[i - 1] + (values[i] - values[i - 1]) * t
    }
}
