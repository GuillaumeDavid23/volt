package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.energy.ParamOrigin
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.SegmentConditions

/**
 * What the driver may read on the dashboard of an electric car, all optional, turned into the one starting correction
 * of the model. The mean consumption already holds that car's weather, heating and driving, so it only moves the
 * model part of the way, and less for a car whose figures are published; real trips then replace it
 * ([LearnedConsumption.prior]). It says nothing of the battery: capacity and health stay apart.
 */
object DashboardFigures {
    /** Unknown weather, traffic and age of the mean: half of the gap for a known car, more for class defaults. */
    private const val KNOWN_CAR_WEIGHT = 0.5
    private const val CLASS_DEFAULT_WEIGHT = 0.8
    const val MIN_PRIOR = 0.8
    const val MAX_PRIOR = 1.3

    /** A mean outside of it is a typing error, not a car. */
    private val PLAUSIBLE_WH_KM = 80.0..450.0
    private const val WH_PER_KWH = 1000.0
    private const val FULL = 100.0

    /** Mixed driving in a mild year, the trip a mean consumption stands for. */
    private val MIX = listOf(28.0 to 0.15, 45.0 to 0.20, 70.0 to 0.30, 90.0 to 0.15, 120.0 to 0.20)
        .map { (kmh, share) -> RouteSegment(share, kmh) }
    private val MILD = SegmentConditions(outsideTempC = 12.0)

    /** Starting factor of [model] for a car whose dashboard shows [meanWhKm]; 1.0 when it cannot be used. */
    @JvmStatic
    fun prior(model: PhysicsEnergyModel, meanWhKm: Double?): Double {
        if (meanWhKm == null || meanWhKm !in PLAUSIBLE_WH_KM) return 1.0
        val expected = MIX.sumOf { model.segment(it, MILD).totalWh } / MIX.sumOf { it.lengthKm }
        val classDefault = model.params.origin == ParamOrigin.CLASS_DEFAULT
        val weight = if (classDefault) CLASS_DEFAULT_WEIGHT else KNOWN_CAR_WEIGHT
        return (1 + weight * (meanWhKm / expected - 1)).coerceIn(MIN_PRIOR, MAX_PRIOR)
    }

    /**
     * Mean consumption behind the range the car shows: the car divides its energy by it. [capacityKwh] is the real
     * one, so an aged battery is not read as a higher consumption. Null when a figure is missing or absurd.
     */
    @JvmStatic
    fun meanFromRange(rangeKm: Double, socPercent: Double, capacityKwh: Double): Double? {
        if (!(rangeKm > 0) || !(socPercent > 0) || !(capacityKwh > 0)) return null
        return (capacityKwh * socPercent / FULL / rangeKm * WH_PER_KWH).takeIf { it in PLAUSIBLE_WH_KM }
    }
}
