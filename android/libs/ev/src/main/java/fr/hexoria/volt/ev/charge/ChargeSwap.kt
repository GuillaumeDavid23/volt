package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.trip.StopReplacement

/**
 * A charger to go to instead of the next planned one, reported out of service while driving. Distances from the car.
 *
 * @param kept the charges after it, with the levels they have then.
 * @param arrivalPercent estimated level at the destination.
 */
data class ChargeSwap(
    val brokenId: String,
    val stop: ChargeStop,
    val kept: List<ChargeStop>,
    val arrivalPercent: Double,
    val detourS: Double,
) {
    /** The same [drivenKm] further, null once the driver can no longer prepare for it. */
    fun after(drivenKm: Double): ChargeSwap? {
        val on = stop.stationOnRoute
        val km = on.routeKm - drivenKm
        return copy(stop = stop.copy(stationOnRoute = on.copy(routeKm = km))).takeIf {
            km >=
                ChargeSwapFinder.MIN_AHEAD_KM
        }
    }
}

/** Looks for a [ChargeSwap], by the rules of « Remplacer » in the trip preparation ([StopReplacement]). Pure. */
class ChargeSwapFinder(
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences,
) {
    /**
     * The best charger that takes the place of the first of [planned] and keeps the other stops and every reserve.
     *
     * @param rest the route still ahead.
     * @param destination the arrival at the destination without any charge.
     * @param planned the charges ahead in route order, [StationOnRoute.routeKm] counted from the car, as in [stations].
     * @param between where the stop can be without changing the order of the driver's own stops.
     */
    fun find(
        rest: List<RouteSegment>,
        destination: ArrivalNow,
        planned: List<ChargeStop>,
        stations: List<StationOnRoute>,
        between: ClosedFloatingPointRange<Double> = 0.0..Double.MAX_VALUE,
    ): ChargeSwap? {
        val broken = planned.firstOrNull()?.stationOnRoute?.station?.id ?: return null
        val start = destination.percent + estimator.routeKwh(rest) / profile.usableCapacityKwh * FULL
        val plan = ChargePlan(true, planned, destination.percent, 0.0, 0.0)
        val asked = EnRouteChargePlanner(profile, estimator, prefs)
        val able = stations.filter {
            it.routeKm >= MIN_AHEAD_KM && it.routeKm in between && it.station.powerForKw(profile) > 0 &&
                // Reached even if the road costs more than expected.
                asked.at(rest, it.routeKm, destination).prudentPercent >= prefs.stationMinSocPercent
        }
        val best = StopReplacement
            .choices(rest, plan, broken, able, start.coerceIn(0.0, FULL), profile, estimator, prefs)
            .firstOrNull { it.keepsOthers && !it.closedThen } ?: return null
        val (stop, kept) = best.plan.stops.partition { it.stationOnRoute.station.id == best.station.station.id }
        val detourS = best.station.detourS(prefs.detourSpeedKmh)
        return ChargeSwap(broken, stop.first(), kept, best.plan.arrivalSocPercent, detourS)
    }

    companion object {
        private const val FULL = 100.0

        /** Closer, there is no time to ask, answer and change the route. */
        const val MIN_AHEAD_KM = 3.0
    }
}
