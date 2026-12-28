package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The road after a charge, up to the next planned charge ([toNextCharge]) or else to the destination: what it takes
 * from the battery, in points, and by how many it may be off. Beyond the next charge, its own level decides.
 */
data class RoadAhead(val points: Double, val spreadPoints: Double, val toNextCharge: Boolean) {
    /** Level on arriving after leaving at [leaveAt] %, rounded down; below 0 when the car does not get there. */
    fun arrivalPercent(leaveAt: Double): Int = floor(leaveAt - points + ROUNDING).toInt()

    /** Level to leave with to arrive with [arrival] %, rounded up; above 100 when one charge cannot give it. */
    fun leaveAt(arrival: Int): Int = ceil(arrival + points - ROUNDING).toInt()

    companion object {
        private const val ROUNDING = 1e-6

        /** [rest] is the route still ahead, [nextChargeKm] how far on it the next planned charge is. */
        fun of(
            rest: List<RouteSegment>,
            nextChargeKm: Double?,
            profile: VehicleProfile,
            estimator: EnergyConsumptionEstimator,
        ): RoadAhead? {
            val leg = nextChargeKm?.let { EnRouteChargePlanner.until(rest, it) } ?: rest
            if (leg.isEmpty()) return null
            fun points(kwh: Double) = kwh / profile.usableCapacityKwh * 100
            return RoadAhead(
                points(estimator.routeKwh(leg)),
                points(leg.sumOf { estimator.planningMarginKwh(it) }),
                nextChargeKm != null,
            )
        }
    }
}

/** What the charge must still give for the level wanted on arriving, with the times of [ChargeSession]. */
sealed interface ArrivalGoal {
    /** Level on arriving; 0 or less when the car does not get there. */
    val arrivalPercent: Int

    /** [minutes] more, up to [leaveAt] %. */
    data class ChargeMore(val minutes: Int, val leaveAt: Int, override val arrivalPercent: Int) : ArrivalGoal

    /** The level wanted is reached: this is what leaving now gives. */
    data class Ready(override val arrivalPercent: Int) : ArrivalGoal

    /** More than a full battery would be needed: this is what a full one gives. */
    data class OutOfReach(override val arrivalPercent: Int) : ArrivalGoal

    companion object {
        private const val FULL = 100.0

        /**
         * At [level] %, charging up to the target of [session]. [wanted] is the level on arriving the driver asked for,
         * null when they chose the target instead.
         */
        fun of(session: ChargeSession, level: Double, road: RoadAhead, wanted: Int? = null): ArrivalGoal {
            val target = session.targetSoc
            if (wanted != null && road.leaveAt(wanted) > FULL) return OutOfReach(road.arrivalPercent(FULL))
            return when (val eta = ChargeEta.of(level, target, session.minutesBetween(level, target))) {
                is ChargeEta.Minutes -> ChargeMore(eta.minutes, target.toInt(), road.arrivalPercent(target))
                ChargeEta.Reached -> Ready(road.arrivalPercent(level))
            }
        }
    }
}
