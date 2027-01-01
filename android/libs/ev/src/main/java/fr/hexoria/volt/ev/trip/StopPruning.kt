package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TopUpChoice
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.floor

/**
 * What [StopPruning.prune] kept, in route order, and what it took off. A last stop that must stay for less than
 * [TopUpChoice.MAX_POINTS] adds enough to be worth it, as in a new plan: the stops of a trip taken up come back without
 * what the plan made of them, and 23 % announced on arriving became 15 %.
 */
data class Pruned(
    val kept: List<ChargeStop>,
    val keptKm: List<Double>,
    val removed: List<ChargeStop>,
    /** The check of the route with [kept] only. */
    val check: PlanCheckResult,
    /** The last stop, removed for bringing a few points of the destination reserve only: said, and offered. */
    val topUp: TopUpChoice? = null,
) {
    val changed: Boolean get() = removed.isNotEmpty()

    /** The stops to check when the route keeps all of [planned]. */
    fun onRouteOf(planned: List<ChargeStop>): List<ChargeStop> = if (changed) planned else kept

    /**
     * Nothing taken off [planned] after all: a stop the check gave nothing to do gets a charge worth stopping for, or
     * the trip would show one of 0 minutes and lose what it announced on arriving.
     */
    fun sparing(planned: List<ChargeStop>): Pruned {
        val gone = removed.map { it.stationOnRoute.station.id }.toSet()
        val all = planned.map {
            if (it.stationOnRoute.station.id in gone) it.copy(atLeastPoints = TopUpChoice.SAFETY_POINTS) else it
        }
        return copy(kept = all, removed = emptyList(), topUp = null)
    }
}

/**
 * Takes VoltNav's useless charging stops off a plan checked on its final route.
 *
 * The planner works on the route without stops; the router, given the chargers, may build another, shorter route
 * where a stop is no longer needed (Rural start → Amiens: plan on 75 km, route through the charger 63 km, stop at
 * 29 → 29 %, 0 kWh). Such a stop, below [PlanCheck.MIN_USEFUL_POINTS], is removed when the check without it still
 * keeps every margin it kept with it. A last one adding a few points of the destination reserve only is
 * dropped by the planner's rule ([TopUpChoice.skipped]). The driver's own stops ([isDriverStop]) are never removed
 * here: only the driver takes them off.
 */
object StopPruning {
    @Suppress("LongParameterList")
    fun prune(
        route: List<RouteSegment>,
        stopKm: List<Double>,
        stops: List<ChargeStop>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        prefs: PlannerPreferences,
        isDriverStop: (ChargeStop) -> Boolean,
        conditions: TripConditions = TripConditions(),
    ): Pruned {
        require(stopKm.size == stops.size) { "One position per stop" }
        // What each stop is needed for on this route, not what it adds to be worth stopping.
        val needs = stops.associateWith { it.copy(atLeastPoints = 0.0) }
        fun check(s: List<ChargeStop>, km: List<Double>) =
            PlanCheck.run(route, km, s.map(needs::getValue), startSocPercent, profile, estimator, prefs, conditions)
        // The driver eats there: the stop is wanted for itself.
        val isKept = { s: ChargeStop -> s.meal != null || isDriverStop(s) }
        var kept = stops
        var keptKm = stopKm
        var current = check(kept, keptKm)
        val removed = ArrayList<ChargeStop>()
        var candidate = leastUseful(current, isKept)
        while (candidate != null) {
            val i: Int = candidate
            val nextStops = kept.filterIndexed { j, _ -> j != i }
            val nextKm = keptKm.filterIndexed { j, _ -> j != i }
            val next = check(nextStops, nextKm)
            candidate = if (holds(next, current)) {
                removed += kept[i]
                kept = nextStops
                keptKm = nextKm
                current = next
                leastUseful(current, isKept)
            } else {
                null
            }
        }
        val last = current.legs.getOrNull(kept.lastIndex)?.takeIf { it.stop != null && !isKept(it.stop) }
        val without = last?.takeIf { onlyForReserve(it, current.legs.last().km, prefs) }
            ?.let { check(kept.dropLast(1), keptKm.dropLast(1)) }
            ?.takeIf { arrivesWithMargin(it, current, prefs) }
            ?: return Pruned(
                neverForNothing(worthStopping(kept, last, prefs), current, isKept),
                keptKm,
                removed,
                current,
            )
        return Pruned(
            kept.dropLast(1),
            keptKm.dropLast(1),
            removed + kept.last(),
            without,
            // An earlier charge may go a little further and keep the reserve: nothing to say.
            choice(last, kept.last(), current, without, prefs).takeIf { without.shortfalls.arrivalPercent > 0 },
        )
    }

    /** The planner's rule for a charge of a point or two that cannot be skipped; [last] is null for a driver's stop. */
    private fun worthStopping(kept: List<ChargeStop>, last: Leg?, prefs: PlannerPreferences): List<ChargeStop> {
        if (last == null || prefs.strictArrivalReserve || prefs.keepLastTopUp == true) return kept
        val stop = kept.last()
        if (stop.atLeastPoints > 0 || last.chargedPoints !in EPSILON..<TopUpChoice.MAX_POINTS) return kept
        return kept.dropLast(1) + stop.copy(atLeastPoints = TopUpChoice.SAFETY_POINTS)
    }

    /**
     * A stop that charges nothing and still cannot go: the two legs hold by themselves, but the estimate is too
     * uncertain for the way in one go. The charge that makes it sure is worth more than 0 minutes there.
     */
    private fun neverForNothing(kept: List<ChargeStop>, check: PlanCheckResult, isKept: (ChargeStop) -> Boolean) =
        kept.mapIndexed { i, stop ->
            val nothing = check.legs[i].chargedPoints < EPSILON && stop.atLeastPoints <= 0 && !isKept(stop)
            if (nothing) stop.copy(atLeastPoints = TopUpChoice.SAFETY_POINTS) else stop
        }

    private fun onlyForReserve(last: Leg, kmBeforeArrival: Double, prefs: PlannerPreferences): Boolean =
        TopUpChoice.skipped(last.chargedPoints, kmBeforeArrival) && !prefs.strictArrivalReserve &&
            prefs.keepLastTopUp != true

    /** Going on directly still keeps the margin of a charger, and falls no shorter at the stops before. */
    private fun arrivesWithMargin(after: PlanCheckResult, before: PlanCheckResult, prefs: PlannerPreferences): Boolean {
        val leg = after.legs.last()
        val reserve = prefs.legReservePercent(prefs.stationMinSocPercent, leg.spreadPercent, after.legs.size == 1)
        return after.feasible && after.shortfalls.stopPercent <= before.shortfalls.stopPercent + EPSILON &&
            leg.socArrival >= reserve
    }

    private fun choice(
        last: Leg,
        stop: ChargeStop,
        with: PlanCheckResult,
        without: PlanCheckResult,
        prefs: PlannerPreferences,
    ) = TopUpChoice(
        stop = stop,
        kmBeforeArrival = with.legs.last().km,
        extraS = last.chargeTimeS + stop.stationOnRoute.detourS(prefs.detourSpeedKmh),
        arrivalWithPercent = with.arrivalSocPercent,
        arrivalWithoutPercent = floor(without.arrivalSocPercent),
        kept = false,
    )

    /** Index of the automatic stop adding the fewest points, below the useful minimum; null when there is none. */
    private fun leastUseful(check: PlanCheckResult, isKept: (ChargeStop) -> Boolean): Int? = check.legs.withIndex()
        .filter { (_, leg) -> leg.stop != null && !leg.chargesUsefully && !isKept(leg.stop) }
        .minByOrNull { (_, leg) -> leg.chargedPoints }
        ?.index

    /**
     * No worse than [before]: still feasible, and no margin shortfall the plan with the stop did not have, beyond the
     * rounding every plan is allowed ([TripPreparation.holds]): nobody stops five minutes for half a point.
     */
    private fun holds(after: PlanCheckResult, before: PlanCheckResult): Boolean = TripPreparation.holds(after) ||
        ((after.feasible || !before.feasible) && after.shortfallPercent <= before.shortfallPercent + EPSILON)

    /**
     * [plan] without the stops [pruned] removed: their charge and planned detour are taken off. The figures are the
     * planner's until the route without them is built and checked again.
     */
    fun planWithout(plan: ChargePlan, pruned: Pruned, prefs: PlannerPreferences): ChargePlan {
        val removed = pruned.removed
        if (removed.isEmpty()) return plan
        val ids = removed.map { it.stationOnRoute.station.id }.toSet()
        val left = plan.stops.filterNot { it.stationOnRoute.station.id in ids }
        val gone = plan.stops.filter { it.stationOnRoute.station.id in ids }
        return plan.copy(
            stops = left,
            driveTimeS = plan.driveTimeS - gone.sumOf { it.stationOnRoute.detourS(prefs.detourSpeedKmh) },
            chargeTimeS = left.sumOf { it.chargeTimeS },
            relaxedArrivalPercent = pruned.topUp?.let { minOf(prefs.stationMinSocPercent, prefs.arrivalMinSocPercent) }
                ?: plan.relaxedArrivalPercent,
            topUp = pruned.topUp ?: plan.topUp?.takeUnless { it.kept && it.stop.stationOnRoute.station.id in ids },
        )
    }

    private const val EPSILON = 1e-6
}
