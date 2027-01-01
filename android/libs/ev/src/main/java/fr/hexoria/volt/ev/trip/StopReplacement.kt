package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.PassingTimes
import fr.hexoria.volt.ev.cost.Money
import kotlin.math.abs

/**
 * « Remplacer » one charging stop of a ready plan (Alpha 4, Royan: replacing IONITY Longué dropped two other stops
 * and added 40 min, because the whole trip was planned again without it).
 *
 * The other stops stay where they are. Each charger near the replaced one is tried in its place and the trip is
 * checked leg by leg ([PlanCheck], each stop charging just enough for the next leg) on the route without stops. The
 * choices are ranked as the planner ranks chargers: time (driving, detour, charging), money at the driver's
 * seconds per euro, and the driver's network and limit preferences ([fr.hexoria.volt.ev.charge.ChargeChoicePrefs]).
 * A choice that keeps every margin with the other stops ([Choice.keepsOthers]) replaces only that stop. Otherwise the
 * stops before it stay, and the rest of the trip after it is planned again ([EVRoutePlanner] from a charge to the
 * allowed maximum there); the screen says so before the driver picks it. A charger the car cannot reach from the
 * previous stop, or after which no plan reaches the destination, is not offered.
 *
 * Every choice offered holds the plan's own rules: the check leg by leg keeps every margin and reserve of [prefs]
 * (the margins the shown plan was made with), never only the hard floor (campaign 5, N4, Amiens 30 %: the only
 * choice, Oreve, reached Amiens above the floor but under the reserve; once built, « Route check short by 2.06
 * points », then « No feasible trip »).
 */
object StopReplacement {
    /** How far along the route, before or after the replaced stop, a charger can take its place. */
    const val WINDOW_KM = 40.0

    /** Choices shown at most. */
    const val MAX_CHOICES = 8

    /**
     * One charger that can take the place of the replaced stop.
     *
     * @param plan the trip with this charger in place of the replaced one, charge targets from the check: the other
     * stops when [keepsOthers], else the stops before it and a new plan after it.
     * @param extraS total trip time (driving, detours, charging) against the current plan; negative when faster.
     * @param price money of the charge at this charger; unknown without pricing.
     * @param perceivedS [totalS] plus money as time and preference penalties: only to sort the choices, never shown.
     */
    data class Choice(
        val station: StationOnRoute,
        val plan: ChargePlan,
        val keepsOthers: Boolean,
        val totalS: Double,
        val extraS: Double,
        val price: Money,
        val perceivedS: Double,
    ) {
        /** Declared closed when the car would be there: offered last, and said. */
        val closedThen: Boolean
            get() = plan.stops.any { it.stationOnRoute.station.id == station.station.id && it.closedThen }
    }

    /**
     * Chargers able to replace [replacedId] in [plan], best first: those keeping the other stops, then by perceived
     * cost. [route] is the route without stops the plan was made on, [stations] the chargers along it (already
     * without the excluded ones), [startSocPercent] the departure level. Empty when the stop is not in the plan.
     */
    @Suppress("LongParameterList")
    fun choices(
        route: List<RouteSegment>,
        plan: ChargePlan,
        replacedId: String,
        stations: List<StationOnRoute>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        prefs: PlannerPreferences,
    ): List<Choice> {
        val index = plan.stops.indexOfFirst { it.stationOnRoute.station.id == replacedId }
        if (index < 0) return emptyList()
        val replaced = plan.stops[index].stationOnRoute
        val taken = plan.stops.map { it.stationOnRoute.station.id }.toSet()
        // Between the previous and the next stop: a charger past them would reorder the trip.
        val previous = plan.stops.getOrNull(index - 1)?.stationOnRoute?.routeKm ?: 0.0
        val next = plan.stops.getOrNull(index + 1)?.stationOnRoute?.routeKm ?: Double.MAX_VALUE
        val window = (replaced.routeKm - WINDOW_KM)..(replaced.routeKm + WINDOW_KM)
        val current = evaluate(route, plan.stops, startSocPercent, profile, estimator, prefs)
        val others = plan.stops.filterIndexed { i, _ -> i != index }
        val candidates = stations
            .filter { it.station.id !in taken && it.routeKm in window && it.routeKm > previous && it.routeKm < next }
            .filter { it.station.powerForKw(profile) >= prefs.minStationPowerKw }
            .filter { it.station.availability != Availability.OUT_OF_SERVICE }
            .sortedBy { abs(it.routeKm - replaced.routeKm) }
        val keeping = candidates.map { candidate ->
            val stops = (others + ChargeStop(candidate, 0.0, 0.0, 0.0)).sortedBy { it.stationOnRoute.routeKm }
            candidate to evaluate(route, stops, startSocPercent, profile, estimator, prefs)
        }
        val (kept, short) = keeping.partition { (_, e) -> e.check.feasible && e.check.comfortable }
        // Planning the rest again costs a planner run: only for the nearest few, when too few chargers keep the plan.
        val rest = short.take((MAX_CHOICES - kept.size).coerceAtLeast(0)).mapNotNull { (candidate, _) ->
            val ahead = stations.filter { it.station.id != replacedId }
            replanAfter(route, others, candidate, ahead, startSocPercent, profile, estimator, prefs)
                ?.let { candidate to it }
        }
        val choices = kept.map { (c, e) -> choice(c, e, true, current, profile, prefs) } +
            rest.map { (c, e) -> choice(c, e, false, current, profile, prefs) }
        return choices.sortedWith(
            compareBy<Choice> { it.closedThen }
                .thenByDescending { it.keepsOthers }
                .thenByDescending { prefs.choice.wants(it.station.station, profile) }
                .thenBy { it.perceivedS }
                .thenBy { abs(it.station.routeKm - replaced.routeKm) },
        ).take(MAX_CHOICES)
    }

    @Suppress("LongParameterList")
    private fun choice(
        candidate: StationOnRoute,
        e: Evaluated,
        keepsOthers: Boolean,
        current: Evaluated,
        profile: VehicleProfile,
        prefs: PlannerPreferences,
    ): Choice {
        val stop = e.plan.stops.first { it.stationOnRoute.station.id == candidate.station.id }
        val price = prefs.pricing?.price(
            candidate.station,
            (stop.departureSocPercent - stop.arrivalSocPercent) / 100 * profile.usableCapacityKwh,
            stop.chargeTimeS,
            prefs.departureMinuteOfDay,
        )
        val eur = (price?.money as? Money.Known)?.eur ?: 0.0
        val penalty = prefs.choice.penaltyS(
            candidate.station.network,
            price?.takeIf { it.known }?.eurPerKwh,
            candidate.detourS(prefs.detourSpeedKmh) / S_PER_MIN,
        )
        return Choice(
            station = candidate,
            plan = e.plan,
            keepsOthers = keepsOthers,
            totalS = e.totalS,
            extraS = e.totalS - current.totalS,
            price = price?.money ?: Money.unknown("price"),
            perceivedS = e.totalS + eur * prefs.choice.secondsPerEuroSaved + penalty,
        )
    }

    /**
     * The stops before [candidate] kept, [candidate] charged up to the allowed maximum, and a new plan from there to
     * the destination with the chargers after it. Null when the result does not keep the plan's margins.
     */
    @Suppress("LongParameterList")
    private fun replanAfter(
        route: List<RouteSegment>,
        others: List<ChargeStop>,
        candidate: StationOnRoute,
        stations: List<StationOnRoute>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        prefs: PlannerPreferences,
    ): Evaluated? {
        val before = others.filter { it.stationOnRoute.routeKm < candidate.routeKm }
        val at = candidate.routeKm
        val rest = ChargeReplanner.remaining(route, at)
        val ahead = stations
            .filter { it.routeKm - at > ChargeReplanner.LEAVING_KM && it.station.id != candidate.station.id }
            .map { it.copy(routeKm = it.routeKm - at) }
        val fromThere = prefs.leavingAt(PassingTimes(route, before, prefs).at(at))
        val after = EVRoutePlanner(profile, estimator).plan(rest, prefs.maxChargeSocPercent, ahead, fromThere)
        if (!after.feasible) return null
        val stops = before + ChargeStop(candidate, 0.0, 0.0, 0.0) + after.stops.map {
            it.copy(stationOnRoute = it.stationOnRoute.copy(routeKm = it.stationOnRoute.routeKm + at))
        }
        return evaluate(route, stops, startSocPercent, profile, estimator, prefs)
            .takeIf { it.check.feasible && it.check.comfortable }
    }

    private class Evaluated(val plan: ChargePlan, val check: PlanCheckResult, val totalS: Double)

    @Suppress("LongParameterList")
    private fun evaluate(
        route: List<RouteSegment>,
        stops: List<ChargeStop>,
        startSocPercent: Double,
        profile: VehicleProfile,
        estimator: EnergyConsumptionEstimator,
        prefs: PlannerPreferences,
    ): Evaluated {
        val check = PlanCheck.run(
            route,
            stops.map { it.stationOnRoute.routeKm },
            stops,
            startSocPercent,
            profile,
            estimator,
            prefs,
        )
        val detourS = stops.sumOf { it.stationOnRoute.detourS(prefs.detourSpeedKmh) }
        val charged = check.legs.mapNotNull { leg ->
            leg.stop?.copy(
                arrivalSocPercent = leg.socArrival,
                departureSocPercent = leg.chargeTo ?: leg.socArrival,
                chargeTimeS = leg.chargeTimeS,
            )
        }
        val plan = ChargePlan(
            feasible = check.feasible,
            stops = PassingTimes(route, charged, prefs).timed(),
            arrivalSocPercent = check.arrivalSocPercent,
            driveTimeS = check.driveTimeS + detourS,
            chargeTimeS = check.chargeTimeS,
        )
        return Evaluated(plan, check, plan.totalTimeS)
    }

    private const val S_PER_MIN = 60.0
}
