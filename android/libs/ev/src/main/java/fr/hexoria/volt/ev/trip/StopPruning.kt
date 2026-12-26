package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile

/** What [StopPruning.prune] kept, in route order, and what it took off. */
data class Pruned(
    val kept: List<ChargeStop>,
    val keptKm: List<Double>,
    val removed: List<ChargeStop>,
    /** The check of the route with [kept] only. */
    val check: PlanCheckResult,
) {
    val changed: Boolean get() = removed.isNotEmpty()
}

/**
 * Takes VoltNav's useless charging stops off a plan checked on its final route.
 *
 * The planner works on the route without stops; the router, given the chargers, may build another, shorter route
 * where a stop is no longer needed (Rural start → Amiens: plan on 75 km, route through the charger 63 km, stop at
 * 29 → 29 %, 0 kWh). Such a stop, below [PlanCheck.MIN_USEFUL_POINTS], is removed when the check without it still
 * keeps every margin it kept with it. The driver's own stops ([isDriverStop]) are never removed here: only the driver
 * takes them off.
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
        fun check(s: List<ChargeStop>, km: List<Double>) =
            PlanCheck.run(route, km, s, startSocPercent, profile, estimator, prefs, conditions)
        var kept = stops
        var keptKm = stopKm
        var current = check(kept, keptKm)
        val removed = ArrayList<ChargeStop>()
        var candidate = leastUseful(current, isDriverStop)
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
                leastUseful(current, isDriverStop)
            } else {
                null
            }
        }
        return Pruned(kept, keptKm, removed, current)
    }

    /** Index of the automatic stop adding the fewest points, below the useful minimum; null when there is none. */
    private fun leastUseful(check: PlanCheckResult, isDriverStop: (ChargeStop) -> Boolean): Int? =
        check.legs.withIndex()
            .filter { (_, leg) -> leg.stop != null && !leg.chargesUsefully && !isDriverStop(leg.stop) }
            .minByOrNull { (_, leg) -> leg.chargedPoints }
            ?.index

    /**
     * No worse than [before]: still feasible, and no margin shortfall the plan with the stop did not have, beyond the
     * rounding every plan is allowed ([TripPreparation.holds]): nobody stops five minutes for half a point.
     */
    private fun holds(after: PlanCheckResult, before: PlanCheckResult): Boolean = TripPreparation.holds(after) ||
        ((after.feasible || !before.feasible) && after.shortfallPercent <= before.shortfallPercent + EPSILON)

    /**
     * [plan] without [removed]: their charge and planned detour are taken off. The figures are the planner's until the
     * route without them is built and checked again.
     */
    fun planWithout(plan: ChargePlan, removed: List<ChargeStop>, prefs: PlannerPreferences): ChargePlan {
        if (removed.isEmpty()) return plan
        val ids = removed.map { it.stationOnRoute.station.id }.toSet()
        val left = plan.stops.filterNot { it.stationOnRoute.station.id in ids }
        val gone = plan.stops.filter { it.stationOnRoute.station.id in ids }
        return plan.copy(
            stops = left,
            driveTimeS = plan.driveTimeS - gone.sumOf { it.stationOnRoute.detourS(prefs.detourSpeedKmh) },
            chargeTimeS = left.sumOf { it.chargeTimeS },
            topUp = plan.topUp?.takeUnless { it.kept && it.stop.stationOnRoute.station.id in ids },
        )
    }

    private const val EPSILON = 1e-6
}
