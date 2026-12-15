package fr.hexoria.volt.ev

import kotlin.math.max

/** One stretch of route with homogeneous conditions. Elevation and temperature are optional. */
data class RouteSegment(val lengthKm: Double, val speedKmh: Double, val elevationDeltaM: Double = 0.0)

/** Conditions shared by the whole trip. Null = unknown, the model then uses neutral values. */
data class TripConditions(val outsideTempC: Double? = null, val hvacOn: Boolean = true)

/**
 * Explainable energy model, deliberately simple:
 *  - rolling + aero: reference consumption scaled by a speed curve (aero grows with v²);
 *  - elevation: m·g·h, with regeneration recovering part of it downhill;
 *  - temperature: extra loss below 15 °C (battery + heating), small above 25 °C (A/C);
 *  - learning: a single correction factor fitted on real trips (see [learn]).
 */
class EnergyConsumptionEstimator(private val profile: VehicleProfile, correctionFactor: Double = 1.0) {
    var correctionFactor: Double = correctionFactor
        private set

    /** Energy in kWh for a segment. Negative values are possible on long descents. */
    fun segmentKwh(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        val whKm = profile.referenceConsumptionWhKm * speedFactor(segment.speedKmh) * temperatureFactor(conditions)
        val tractionKwh = whKm * segment.lengthKm / 1000.0
        val potentialKwh = profile.massKg * GRAVITY * segment.elevationDeltaM / JOULES_PER_KWH
        // Climbing costs more than m·g·h (drivetrain losses); descending only gives part of it back.
        val elevationKwh = if (potentialKwh >=
            0
        ) {
            potentialKwh / DRIVETRAIN_EFFICIENCY
        } else {
            potentialKwh * REGEN_EFFICIENCY
        }
        return (tractionKwh + elevationKwh) * correctionFactor
    }

    fun routeKwh(segments: List<RouteSegment>, conditions: TripConditions = TripConditions()): Double =
        segments.sumOf { segmentKwh(it, conditions) }

    /**
     * Update the correction factor with a finished trip (or trip part):
     * exponential moving average of measured / predicted, bounded to avoid one odd trip ruining the model.
     */
    fun learn(predictedKwh: Double, measuredKwh: Double, distanceKm: Double) {
        if (distanceKm < MIN_LEARN_DISTANCE_KM || predictedKwh <= 0.0 || measuredKwh <= 0.0) return
        val uncorrected = predictedKwh / correctionFactor
        val observed = (measuredKwh / uncorrected).coerceIn(MIN_FACTOR, MAX_FACTOR)
        correctionFactor = correctionFactor * (1 - LEARNING_RATE) + observed * LEARNING_RATE
    }

    private fun speedFactor(speedKmh: Double): Double {
        // Split reference into ~45 % constant losses and ~55 % aero, aero scaling with v².
        val ratio = max(speedKmh, MIN_SPEED_KMH) / profile.referenceSpeedKmh
        return CONSTANT_SHARE + (1 - CONSTANT_SHARE) * ratio * ratio
    }

    private fun temperatureFactor(conditions: TripConditions): Double {
        val t = conditions.outsideTempC ?: return 1.0
        return when {
            t < COLD_C -> 1.0 + (COLD_C - t) * (if (conditions.hvacOn) COLD_LOSS_PER_C_HVAC else COLD_LOSS_PER_C)
            t > HOT_C && conditions.hvacOn -> 1.0 + (t - HOT_C) * HOT_LOSS_PER_C
            else -> 1.0
        }
    }

    private companion object {
        const val GRAVITY = 9.81
        const val JOULES_PER_KWH = 3_600_000.0
        const val DRIVETRAIN_EFFICIENCY = 0.88
        const val REGEN_EFFICIENCY = 0.6
        const val CONSTANT_SHARE = 0.45
        const val MIN_SPEED_KMH = 20.0
        const val COLD_C = 15.0
        const val HOT_C = 25.0
        const val COLD_LOSS_PER_C = 0.008
        const val COLD_LOSS_PER_C_HVAC = 0.015
        const val HOT_LOSS_PER_C = 0.01
        const val LEARNING_RATE = 0.2
        const val MIN_FACTOR = 0.6
        const val MAX_FACTOR = 1.6
        const val MIN_LEARN_DISTANCE_KM = 5.0
    }
}
