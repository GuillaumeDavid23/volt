package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.TripPreparation

/**
 * Stops changed while driving are accepted on an estimated way there: the road really built through them may take more.
 * The guidance already follows it, so the trip is checked again by the rule of the preparation
 * ([PlanCheck.HARD_FLOOR_PERCENT], every doubt counted) and the driver is told at once when it no longer holds.
 */
class BuiltRouteCheck(
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences,
) {
    /**
     * An arrival under the floor, [km] ahead.
     *
     * @param next at the next point where the car stops: the destination, or the first charge.
     */
    data class Gap(val km: Double, val percent: Double, val prudentPercent: Double, val next: Boolean)

    /**
     * @param gap the first arrival the battery does not cover, null when there is none.
     * @param charges with the levels to leave each stop at on this route.
     */
    class Result(val gap: Gap?, val charges: List<ChargeStop>)

    /**
     * @param rest the route from the car.
     * @param charges ahead on it, [fr.hexoria.volt.ev.StationOnRoute.routeKm] from the car.
     * @param told the driver is being told: it takes a little more than the floor to be fine again.
     */
    fun run(rest: List<RouteSegment>, charges: List<ChargeStop>, socPercent: Double, told: Boolean = false): Result {
        val kms = charges.map { it.stationOnRoute.routeKm }
        val floor = PlanCheck.HARD_FLOOR_PERCENT + if (told) ChargeWatch.BACK_TO_FINE else 0.0
        val legs = PlanCheck.run(rest, kms, charges, socPercent, profile, estimator, prefs).legs
        // The stops were proposed with the doubt on the level counted: the first points of it are theirs to lose.
        val doubt = (prefs.startErrorPercent - TripPreparation.ACCEPTED_SHORTFALL_PERCENT).coerceAtLeast(0.0)
        fun prudent(i: Int) = legs[i].prudentArrival - if (i == 0) doubt else 0.0
        val short = legs.indices.firstOrNull { prudent(it) < floor }
        val gap = short?.let { Gap(legs[it].endKm, legs[it].socArrival, prudent(it), next = it == 0) }
        val stops = legs.mapNotNull { leg ->
            leg.stop?.copy(
                arrivalSocPercent = leg.socArrival,
                departureSocPercent = leg.chargeTo ?: leg.socArrival,
                chargeTimeS = leg.chargeTimeS,
            )
        }
        return Result(gap, stops)
    }
}
