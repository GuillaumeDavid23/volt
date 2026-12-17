package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions

/** Where the energy behind a range comes from, best first. Shown to the driver. */
enum class EnergyBasis {
    /** Remaining energy read from the battery and checked on this vehicle ([fr.hexoria.volt.ev.obd.EnergyCheck]). */
    MEASURED_ENERGY,

    /** Battery level × usable capacity × state of health (SoH decoding validated). */
    SOC_AND_HEALTH,

    /** Battery level × usable capacity of a new battery: ageing unknown, the range can be optimistic. */
    SOC_AND_NEW_CAPACITY,
}

/** What the consumption behind a range rests on. */
enum class ConsumptionBasis {
    /** Model corrected by the consumption learned on this vehicle's recent trips. */
    LEARNED,

    /** Model at the known outside temperature. */
    MODEL_AT_TEMPERATURE,

    /** Model alone (mild weather, flat road): the widest band, until trips teach VoltNav this car's consumption. */
    MODEL_ONLY,
}

/**
 * VoltNav's own range, never the car's: [km] is the figure to show, [lowKm]..[highKm] the band it may lie in (its
 * width says how much VoltNav knows), and the two bases say what it rests on.
 */
data class RangeEstimate(
    val km: Double,
    val lowKm: Double,
    val highKm: Double,
    val energyKwh: Double,
    val energyBasis: EnergyBasis,
    val consumptionBasis: ConsumptionBasis,
    /** Consumption behind [km], in Wh/km at [RangeEstimator.RANGE_SPEED_KMH]. */
    val whKm: Double,
    /**
     * Same energy and engine at [RangeEstimator.MOTORWAY_SPEED_KMH] (central estimate, like [km]): the figure to
     * compare with a motorway trip plan, which also keeps a safety margin (A8: 314 km shown, a charge planned at
     * 198 km on the motorway to Royan). Null when the engine gives nothing usable at that speed.
     */
    val motorwayKm: Double? = null,
    /** Outside temperature the estimate was made at (reading, forecast or seasonal default); null when unknown. */
    val outsideTempC: Double? = null,
)

/**
 * Range from one battery reading, without any coefficient fitted on a dashboard and without a fixed winter
 * consumption (audit of 17/12/2026, docs/volt/RANGE_AUDIT.md):
 *  - energy: the remaining energy read on the car once checked ([fr.hexoria.volt.ev.obd.EnergyCheck]), otherwise
 *    level × capacity × SoH, otherwise level × new capacity ([energyKwh]). The SoH is never applied on top of a
 *    measured energy, which already includes it;
 *  - consumption: the model at [RANGE_SPEED_KMH], with the factor learned on this car's trips already in the
 *    estimator and the outside temperature when one is read. The band narrows as VoltNav learns.
 */
object RangeEstimator {
    /** Typical mixed driving speed, the same as before the audit. */
    const val RANGE_SPEED_KMH = 80.0

    /** French motorway speed limit: the second figure of the dashboard. */
    const val MOTORWAY_SPEED_KMH = 130.0

    /** Half-width of the band: learned consumption, model at a known temperature, model alone. */
    const val LEARNED_SPREAD = 0.10
    const val TEMPERATURE_SPREAD = 0.15
    const val MODEL_SPREAD = 0.20

    /**
     * Remaining energy for [battery] with a vehicle of [usableCapacityKwh] (new battery). The same rule feeds the
     * range and the consumption learning, so both speak of the same kWh.
     */
    @JvmStatic
    fun energyKwh(battery: BatteryState, usableCapacityKwh: Double): Pair<Double, EnergyBasis> {
        battery.energyKwh?.let { return it to EnergyBasis.MEASURED_ENERGY }
        val level = battery.socPercent / PERCENT
        battery.sohPercent?.let { return level * usableCapacityKwh * it / PERCENT to EnergyBasis.SOC_AND_HEALTH }
        return level * usableCapacityKwh to EnergyBasis.SOC_AND_NEW_CAPACITY
    }

    /**
     * Energy of a full battery in the same terms as [energyKwh]: what one SoC point is worth for this reading. Falls
     * back to [usableCapacityKwh] near 0 %, where the ratio says nothing.
     */
    @JvmStatic
    fun capacityKwh(battery: BatteryState, usableCapacityKwh: Double): Double {
        if (battery.socPercent < MIN_SOC_FOR_RATIO) return usableCapacityKwh
        return energyKwh(battery, usableCapacityKwh).first / battery.socPercent * PERCENT
    }

    /**
     * @param learned whether the estimator's correction factor rests on enough real driving
     * ([LearnedConsumption.active]); the band then narrows.
     */
    @JvmStatic
    fun estimate(
        battery: BatteryState,
        usableCapacityKwh: Double,
        estimator: EnergyConsumptionEstimator,
        learned: Boolean,
    ): RangeEstimate? {
        val (energy, energyBasis) = energyKwh(battery, usableCapacityKwh)
        val temperature = battery.outsideTempC
        val basis = when {
            learned -> ConsumptionBasis.LEARNED
            temperature != null -> ConsumptionBasis.MODEL_AT_TEMPERATURE
            else -> ConsumptionBasis.MODEL_ONLY
        }
        val conditions = if (basis == ConsumptionBasis.MODEL_AT_TEMPERATURE) {
            TripConditions(outsideTempC = temperature)
        } else {
            TripConditions()
        }
        val whKm = whKmAt(estimator, RANGE_SPEED_KMH, conditions)
        if (!(whKm > 0) || !energy.isFinite() || energy < 0) return null
        val km = energy / whKm * WH_PER_KWH
        val motorwayKm = whKmAt(estimator, MOTORWAY_SPEED_KMH, conditions).takeIf { it > 0 }
            ?.let { energy / it * WH_PER_KWH }
        val usedTemp = if (estimator.physics != null) {
            estimator.environment.resolve(RouteSegment(PER_KM_DISTANCE, RANGE_SPEED_KMH), conditions).first.outsideTempC
        } else {
            temperature
        }
        val spread = when (basis) {
            ConsumptionBasis.LEARNED -> LEARNED_SPREAD
            ConsumptionBasis.MODEL_AT_TEMPERATURE -> TEMPERATURE_SPREAD
            ConsumptionBasis.MODEL_ONLY -> MODEL_SPREAD
        }
        return RangeEstimate(
            km,
            km / (1 + spread),
            km / (1 - spread),
            energy,
            energyBasis,
            basis,
            whKm,
            motorwayKm,
            usedTemp,
        )
    }

    private fun whKmAt(estimator: EnergyConsumptionEstimator, speedKmh: Double, conditions: TripConditions): Double =
        estimator.segmentKwh(RouteSegment(PER_KM_DISTANCE, speedKmh), conditions) / PER_KM_DISTANCE * WH_PER_KWH

    private const val PERCENT = 100.0
    private const val MIN_SOC_FOR_RATIO = 1.0
    private const val WH_PER_KWH = 1000.0
    private const val PER_KM_DISTANCE = 100.0
}
