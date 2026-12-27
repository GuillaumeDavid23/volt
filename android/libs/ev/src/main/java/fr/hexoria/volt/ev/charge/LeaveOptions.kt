package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.trip.PlanCheck
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * What the rest of the trip becomes with the level the car leaves the charger with, by the route check of the plan
 * ([PlanCheck]): the planned charges get shorter, or are no longer needed.
 *
 * @param rest the route still ahead.
 * @param planned the charges planned on it, their distance counted from the car.
 */
class RestOfTrip(
    private val rest: List<RouteSegment>,
    private val planned: List<StationOnRoute>,
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences = PlannerPreferences(),
) {
    /** [laterS] is spent at the [laterCharges] still needed; [reached] is false when the car would run too low. */
    data class Outcome(
        val arrivalPercent: Int,
        val driveS: Double,
        val laterCharges: Int,
        val laterS: Double,
        val reached: Boolean,
    )

    fun leavingAt(percent: Double): Outcome {
        val stops = planned.sortedBy { it.routeKm }
        val marks = stops.map { ChargeStop(it, 0.0, 0.0, 0.0) }
        val check = PlanCheck.run(rest, stops.map { it.routeKm }, marks, percent, profile, estimator, prefs)
        val charges = check.legs.filter { leg -> leg.chargeTo?.let { it > leg.socArrival } == true }
        return Outcome(
            floor(check.arrivalSocPercent).toInt(),
            check.driveTimeS,
            charges.size,
            check.chargeTimeS,
            check.feasible,
        )
    }
}

/** Leaving in [minutes], at [leaveAt] %. */
data class LeaveOption(val minutes: Int, val leaveAt: Int, val outcome: RestOfTrip.Outcome) {
    /** From now to the destination. */
    val totalS: Double get() = minutes * S_PER_MIN + outcome.driveS + outcome.laterS

    companion object {
        private const val S_PER_MIN = 60.0
        private const val FULL = 100
        private const val SAME_MIN = 2
        private val WAITS = listOf(0, 5, 10, 15, 20, 30)
        private val LEVELS = listOf(80, 90, FULL)

        /** « When do you want to leave? »: a few waits, then the usual levels when they come later. */
        fun of(session: ChargeSession, level: Double, trip: RestOfTrip): List<LeaveOption> {
            val waits = WAITS.map { it to session.levelAfter(level, it.toDouble()) }
            val levels = LEVELS.map { it.toDouble() }.filter { it > level }
                .map { session.minutesBetween(level, it).roundToInt() to it }
                .filter { (min, _) -> WAITS.none { abs(it - min) < SAME_MIN } }
            return (waits + levels).sortedBy { it.first }.distinctBy { it.second.toInt() }
                .map { (min, soc) -> LeaveOption(min, soc.toInt(), trip.leavingAt(soc)) }
        }

        /** The one that arrives first among those that arrive; null when none does. */
        fun earliest(options: List<LeaveOption>): LeaveOption? =
            options.filter { it.outcome.reached }.minByOrNull { it.totalS }
    }
}
