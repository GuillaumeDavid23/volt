package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile

/** Energy verdict of one route, by the rules of the shown route's check ([PlanCheck]) and the configured reserves. */
sealed interface EnergyStatus {
    /** Every arrival keeps the configured reserve, at the chargers and at the destination. */
    data object WithinReserve : EnergyStatus

    /**
     * Reachable above the hard floor, but [arrivalPercent] (at the destination, or at a charger when [atCharger]) is
     * under the configured reserve [reservePercent], and no plan of this route found by the planner keeps it.
     */
    data class BelowReserve(val arrivalPercent: Double, val reservePercent: Double, val atCharger: Boolean) :
        EnergyStatus

    /** No plan reaches the destination above the hard floor. */
    data object Unreachable : EnergyStatus

    /**
     * The driver chose this route and, once built with its real detours, the preparation could not validate it (no
     * plan, or the router built another route): said on its card, never hidden.
     */
    data object NotKept : EnergyStatus
}

/**
 * The energy validation of a route card, with the shown route's rules (campaign 4, A5 Amiens 30 %: a card « no
 * charging stop, −1 charge » for a route that arrives at 13 %, under the 15 % reserve, then refused on tap):
 * plan, check leg by leg ([PlanCheck]), and on a check short of the margins plan again with the margins raised
 * ([PlannerPreferences.raisedBy]), at most [TripPreparation.MAX_RETRIES] times, as [TripPreparation] does for the
 * shown route. The road detours are still estimated: only the shown route is checked on the route really built.
 */
object RouteValidation {
    /** [plan] and [check] are those the card shows; [status] is judged against the configured reserves. */
    data class Result(val plan: ChargePlan, val check: PlanCheckResult?, val status: EnergyStatus)

    /**
     * [configured] are the driver's planning preferences (reserves, choice, prices); [plan] plans the route with the
     * given preferences (the stations and the planner are the caller's).
     */
    @Suppress("LongParameterList")
    fun validate(
        route: List<RouteSegment>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        configured: PlannerPreferences,
        plan: (PlannerPreferences) -> ChargePlan,
    ): Result {
        var prefs = configured
        var reachable: Result? = null
        var last: Result? = null
        repeat(TripPreparation.MAX_RETRIES + 1) {
            val p = plan(prefs)
            if (!p.feasible) {
                return reachable
                    ?: withoutCharge(route, startSocPercent, profile, estimator, configured, p)
            }
            // The first leg is judged with the margin the plan was made with, as for the shown route.
            if (p.lowFirstLeg) prefs = withLowFirstLeg(prefs, p)
            // Same for an arrival kept at the charger margin once a last short top-up was dropped (Hesdin).
            p.relaxedArrivalPercent?.let {
                prefs = prefs.copy(arrivalMinSocPercent = minOf(prefs.arrivalMinSocPercent, it))
            }
            val check = PlanCheck.run(
                route,
                p.stops.map { it.stationOnRoute.routeKm },
                p.stops,
                startSocPercent,
                profile,
                estimator,
                prefs,
            )
            val judged = if (p.lowFirstLeg) withLowFirstLeg(configured, p) else configured
            val result = Result(p, check, status(check, judged))
            if (TripPreparation.holds(check)) return result
            if (check.feasible) reachable = result
            last = result
            prefs = prefs.raisedFor(check)
        }
        return reachable ?: checkNotNull(last).copy(status = EnergyStatus.Unreachable)
    }

    /**
     * The verdict of a checked route against [configured] reserves: the worst leg under its reserve (the same
     * reserve as [PlanCheck]: the larger of the minimum and the spread above the hard floor), if any.
     */
    @JvmStatic
    fun status(check: PlanCheckResult, configured: PlannerPreferences): EnergyStatus {
        if (!check.feasible) return EnergyStatus.Unreachable
        var worst: EnergyStatus.BelowReserve? = null
        var gap = 0.0
        check.legs.forEachIndexed { i, leg ->
            val base = when {
                leg.stop == null -> configured.arrivalMinSocPercent
                i == 0 -> configured.firstLegMinSocPercent ?: configured.stationMinSocPercent
                else -> configured.stationMinSocPercent
            }
            val reserve = configured.legReservePercent(base, leg.spreadPercent, first = i == 0)
            // A rounding shortfall the preparation keeps ([TripPreparation.holds]) is not « under the reserve ».
            val short = reserve - leg.socArrival
            if (short > gap && short > TripPreparation.SHORTFALL_TOLERANCE_PERCENT) {
                gap = short
                worst = EnergyStatus.BelowReserve(leg.socArrival, reserve, atCharger = leg.stop != null)
            }
        }
        return worst ?: EnergyStatus.WithinReserve
    }

    /**
     * No plan keeps the margins: the route without any charge, when it still arrives above the hard floor, is said
     * as such (« arrivée 13 %, sous votre réserve de 15 % ») rather than « not reachable ».
     */
    @Suppress("LongParameterList")
    private fun withoutCharge(
        route: List<RouteSegment>,
        soc: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        configured: PlannerPreferences,
        failed: ChargePlan,
    ): Result {
        val check = PlanCheck.run(route, emptyList(), emptyList(), soc, profile, estimator, configured)
        if (!check.feasible) return Result(failed, null, EnergyStatus.Unreachable)
        val plan = ChargePlan(true, emptyList(), check.arrivalSocPercent, check.driveTimeS, 0.0)
        return Result(plan, check, status(check, configured))
    }

    private fun withLowFirstLeg(prefs: PlannerPreferences, plan: ChargePlan) = prefs.copy(
        firstLegMinSocPercent = plan.stops.firstOrNull()?.arrivalSocPercent?.coerceAtMost(prefs.stationMinSocPercent),
    )
}
