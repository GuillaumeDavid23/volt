package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.EnergyContributions
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyUncertainty
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.SegmentConditions
import fr.hexoria.volt.ev.energy.WeatherSource
import fr.hexoria.volt.ev.range.LearnedConsumption
import kotlin.math.max

/**
 * One stretch of route with homogeneous conditions. Elevation and temperature are optional.
 *
 * @param headingDeg direction of travel (0 = north), for the wind; NaN when unknown.
 * @param startS time from the start of the route to this segment (router times), for the weather at the time of
 * passage; 0.0 marks the first segment of a trip (cabin warm-up). NaN when unknown.
 * @param lat start of the segment, for the weather; NaN when unknown.
 */
data class RouteSegment(
    val lengthKm: Double,
    val speedKmh: Double,
    val elevationDeltaM: Double = 0.0,
    val headingDeg: Double = Double.NaN,
    val startS: Double = Double.NaN,
    val lat: Double = Double.NaN,
    val lon: Double = Double.NaN,
)

/** Conditions shared by the whole trip. Null = unknown, the model then uses its environment or neutral values. */
data class TripConditions(val outsideTempC: Double? = null, val hvacOn: Boolean = true)

/**
 * Energy of a route segment, with two engines:
 *  - [EnergyEngine.VERSION] (when [physics] is given): [PhysicsEnergyModel] in the conditions of [environment],
 *    corrected by what was [learned] on this vehicle (by speed, temperature and rain bands);
 *  - [EnergyEngine.LEGACY_VERSION] (Alpha 1-3, kept for the planner's own tests): reference consumption scaled by a
 *    speed curve, simple temperature and elevation terms, a single correction factor.
 */
class EnergyConsumptionEstimator(
    private val profile: VehicleProfile,
    correctionFactor: Double = 1.0,
    val physics: PhysicsEnergyModel? = null,
    val environment: EnergyEnvironment = EnergyEnvironment(),
    val learned: LearnedConsumption? = null,
    private val tripRatio: Double = 1.0,
) {
    var correctionFactor: Double = correctionFactor
        private set

    /** Engine behind every figure of this estimator. */
    val engineVersion: String get() = if (physics != null) EnergyEngine.VERSION else EnergyEngine.LEGACY_VERSION

    /** Same vehicle and learning in another environment (new forecast, new reading, trip started). */
    fun withEnvironment(env: EnergyEnvironment) =
        EnergyConsumptionEstimator(profile, correctionFactor, physics, env, learned, tripRatio)

    /**
     * The same for a car driven or charged a moment ago, that goes on at [nowMs]: the forecasts are those of its times
     * from now, not from when the trip began, and the cabin is not warmed again.
     */
    fun goingOnAt(nowMs: Long) = withEnvironment(environment.copy(departureMs = nowMs, cabinCold = false))

    /** The same with what the current trip showed so far ([fr.hexoria.volt.ev.energy.InTripEnergy]) on top. */
    fun withTripRatio(ratio: Double) =
        EnergyConsumptionEstimator(profile, correctionFactor, physics, environment, learned, ratio)

    /** Energy in kWh for a segment. Negative values are possible on long descents. */
    fun segmentKwh(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        if (physics != null) return contributions(segment, conditions).totalWh / WH_PER_KWH
        val whKm = profile.referenceConsumptionWhKm * speedFactor(segment.speedKmh) * temperatureFactor(conditions)
        val tractionKwh = whKm * segment.lengthKm / 1000.0
        val potentialKwh = profile.massKg * GRAVITY * segment.elevationDeltaM / JOULES_PER_KWH
        // Climbing costs more than m·g·h (drivetrain losses); descending only gives part of it back.
        val elevationKwh = if (potentialKwh >= 0) {
            potentialKwh / DRIVETRAIN_EFFICIENCY
        } else {
            potentialKwh * REGEN_EFFICIENCY
        }
        return (tractionKwh + elevationKwh) * correctionFactor
    }

    /**
     * Prudent energy: the central figure widened by the model's uncertainty ([planningShare]) when it is a cost. The
     * legacy engine has no spread (its margin is in the planner's reserves).
     */
    fun planningSegmentKwh(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double =
        segmentKwh(segment, conditions) + planningMarginKwh(segment, conditions)

    /**
     * How far the energy of [segment] may be off, kWh (prudent minus central; 0 for a descent and for the legacy
     * engine). Plans count legs at their central energy and turn this spread into the arrival margin
     * ([PlannerPreferences.reservePercent]), so prudence is counted once.
     */
    fun planningMarginKwh(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        val kwh = segmentKwh(segment, conditions)
        return if (kwh > 0) kwh * planningShare(segment, conditions) else 0.0
    }

    /** Uncertainty share of [segment] (0 for the legacy engine, whose margin is in the planner's reserves). */
    fun planningShare(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        val model = physics ?: return 0.0
        val source = environment.resolve(segment, conditions).second
        return EnergyUncertainty.PRUDENT_SIGMAS *
            EnergyUncertainty.share(model.params.origin, source, elevationKnown = true, learnedKm = learnedKm())
    }

    /** Raw physics energy of [segment] in kWh, without learned correction (what the learning compares to). */
    fun rawSegmentKwh(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        val model = physics ?: return segmentKwh(segment, conditions) / correctionFactor
        return model.segment(segment, environment.resolve(segment, conditions).first).totalWh / WH_PER_KWH
    }

    /** Physics contributions of [segment], learned correction included in [EnergyContributions.calibrationWh]. */
    fun contributions(segment: RouteSegment, conditions: TripConditions = TripConditions()): EnergyContributions {
        val model = checkNotNull(physics) { "Contributions need the physics engine" }
        val resolved = environment.resolve(segment, conditions).first
        val raw = model.segment(segment, resolved)
        val factor = factorFor(segment, resolved) * tripRatio
        // A correction scales what the car spends, never what a descent gives back.
        val calibration = max(raw.totalWh, 0.0) * (factor - 1)
        return raw.copy(calibrationWh = calibration)
    }

    /** Where the weather of [segment] comes from. */
    fun weatherSource(segment: RouteSegment, conditions: TripConditions = TripConditions()): WeatherSource =
        environment.resolve(segment, conditions).second

    private fun factorFor(segment: RouteSegment, c: SegmentConditions): Double {
        val knowledge = learned ?: return correctionFactor
        if (knowledge.engineVersion != EnergyEngine.VERSION) return 1.0
        return knowledge.factorFor(segment.speedKmh, c.outsideTempC, c.precipitationMmH > 0) *
            knowledge.levelFactorFor(c.packTempC)
    }

    /**
     * How much faster the level falls than the energy leaves the battery at [segment], learned on this vehicle
     * ([LearnedConsumption.levelFactorFor]). It is in every energy of this class, which are counted in points of the
     * level × catalogue kWh: an energy measured on the car takes it too before the two are compared.
     */
    fun levelFactor(segment: RouteSegment, conditions: TripConditions = TripConditions()): Double {
        val knowledge = learned?.takeIf { physics != null && it.engineVersion == EnergyEngine.VERSION } ?: return 1.0
        return knowledge.levelFactorFor(environment.resolve(segment, conditions).first.packTempC)
    }

    private fun learnedKm(): Double =
        learned?.takeIf { it.engineVersion == EnergyEngine.VERSION && it.active }?.km ?: 0.0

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
        const val WH_PER_KWH = 1000.0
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
