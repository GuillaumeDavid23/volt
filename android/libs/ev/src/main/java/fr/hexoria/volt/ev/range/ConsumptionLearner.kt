package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.energy.EnergyEngine
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.PolarityEnergy

/**
 * What VoltNav learned about one vehicle's real consumption: a factor applied to the model's figure (1.0 = the model
 * is right), with how much driving it rests on. Stored with the garage vehicle. How fast the battery level falls for
 * that energy is kept apart ([levelFactorFor]).
 *
 * @param measured true when every trip behind it started and ended on OBD2 levels; typed levels make it an estimate.
 * @param engineVersion energy engine the factor was learned against ([EnergyEngine]); a factor of another engine is
 * not applied ([forEngine]).
 * @param samples the learning windows ([EnergyCalibration]), newest last, at most [ConsumptionLearner.MAX_SAMPLES].
 * @param legacyFactor factor learned against an older engine, kept for reference only (never applied).
 * @param earlier windows learned with [EnergyEngine.PREVIOUS_VERSION], leaving as new ones come. How fast the level
 * fell for a measured energy owes nothing to the engine and goes on; their consumption only counts when it is above
 * the model's ([startingFrom]).
 */
data class LearnedConsumption(
    val factor: Double = 1.0,
    val trips: Int = 0,
    val km: Double = 0.0,
    val measured: Boolean = false,
    val engineVersion: String = EnergyEngine.LEGACY_VERSION,
    val samples: List<CalibrationSample> = emptyList(),
    val legacyFactor: Double? = null,
    /** Where the factor starts from, given by the driver's dashboard ([DashboardFigures]); never stored nor learned. */
    val prior: Double = 1.0,
    val earlier: List<CalibrationSample> = emptyList(),
) {
    /** Whether the factor rests on enough driving to change estimates. */
    val active: Boolean get() = enough(trips, km)

    /** The factor to apply: 1.0 until [active]. */
    val effectiveFactor: Double get() = if (active) factor else 1.0

    /**
     * How far the estimates can lean on what was learned: [LearningConfidence.NONE] until [active], then from the
     * share the learned median really gets (inlier km / (km + [EnergyCalibration.GLOBAL_PRIOR_KM])) and the spread of
     * the windows.
     */
    val confidence: LearningConfidence
        get() {
            if (!active) return LearningConfidence.NONE
            val kept = EnergyCalibration.inliers(consumption)
            val keptKm = kept.sumOf { it.km }
            val weight = keptKm / (keptKm + EnergyCalibration.GLOBAL_PRIOR_KM)
            return when {
                weight >= HIGH_WEIGHT && EnergyCalibration.spread(kept) <= HIGH_MAX_SPREAD -> LearningConfidence.HIGH
                weight >= MEDIUM_WEIGHT -> LearningConfidence.MEDIUM
                else -> LearningConfidence.LOW
            }
        }

    /** Everything learned forgotten (the driver's reset): back to the physics model, same engine. */
    fun cleared(): LearnedConsumption = LearnedConsumption(engineVersion = engineVersion)

    /** Factor for driving at [speedKmh] and [tempC] (bands, else the global one); 1.0 until [active]. */
    fun factorFor(speedKmh: Double, tempC: Double?, wet: Boolean): Double =
        if (active) EnergyCalibration.factor(consumption, factor, speedKmh, tempC, wet) * priorLeft() else prior

    /** The share of [prior] that driving has not replaced yet, as the learned factor is shrunk towards 1.0. */
    private fun priorLeft(): Double {
        val km = EnergyCalibration.inliers(consumption).sumOf { it.km }
        return 1 + (prior - 1) * EnergyCalibration.GLOBAL_PRIOR_KM / (km + EnergyCalibration.GLOBAL_PRIOR_KM)
    }

    /** How much faster the level falls with the battery at [packTempC] ([EnergyCalibration.levelFactor]). */
    fun levelFactorFor(packTempC: Double?): Double =
        if (active || earlierActive) EnergyCalibration.levelFactor(earlier + samples, packTempC) else 1.0

    private val earlierActive: Boolean get() = enough(earlier.size, earlier.sumOf { it.km })

    private val consumption: List<CalibrationSample> by lazy { consumptionOf(samples) }

    /** The consumption part of the windows [of] this engine, the level's part being known from [earlier] too. */
    internal fun consumptionOf(of: List<CalibrationSample>): List<CalibrationSample> =
        EnergyCalibration.consumptionOnly(earlier + of).drop(earlier.size)

    /**
     * What [earlier] says of the consumption, above the model's only: 1.0 when it was found thrifty. Without the rainy
     * windows: that engine counted too little for the rain, this one counts it, and it would be there twice.
     */
    val earlierFactor: Double by lazy {
        val dry = EnergyCalibration.consumptionOnly(earlier).filter { !it.wet }
        val kept = EnergyCalibration.inliers(dry)
        if (enough(
                dry.size,
                dry.sumOf {
                    it.km
                },
            )
        ) {
            EnergyCalibration.globalFactor(kept).coerceIn(1.0, ConsumptionLearner.MAX_FACTOR)
        } else {
            1.0
        }
    }

    /**
     * With the factor the learning starts from: the [dashboard]'s, or [earlierFactor] when it asks for more. A lower
     * one is not applied: it may have been the wind behind or the way down, which it was not compared with.
     */
    fun startingFrom(dashboard: Double): LearnedConsumption =
        copy(prior = if (earlierFactor > 1) maxOf(dashboard, earlierFactor) else dashboard)

    /**
     * This knowledge for [engine]: unchanged when learned against it, otherwise started again from the physics model,
     * the old factor kept in [legacyFactor]. A factor learned against the Alpha 1-3 model compensated what that model
     * left out (cold, heating, climbs); applying it on top of a model that includes them would count them twice.
     */
    fun forEngine(engine: String): LearnedConsumption = when {
        engineVersion == engine -> this

        trips == 0 -> LearnedConsumption(engineVersion = engine, legacyFactor = legacyFactor)

        else -> LearnedConsumption(
            engineVersion = engine,
            legacyFactor = factor,
            earlier = if (engineVersion == EnergyEngine.PREVIOUS_VERSION) samples else emptyList(),
        )
    }

    companion object {
        const val MIN_TRIPS = 2
        const val MIN_KM = 40.0

        private fun enough(trips: Int, km: Double) = trips >= MIN_TRIPS && km >= MIN_KM

        /** The learned median carries at least 3/4 of the factor (300 km of inlier windows)… */
        const val HIGH_WEIGHT = 0.75

        /** …and the windows agree within 8 % on average ([EnergyCalibration.spread]) for a high confidence. */
        const val HIGH_MAX_SPREAD = 0.08

        /** Half of the factor (100 km of inlier windows). */
        const val MEDIUM_WEIGHT = 0.5
    }
}

/** Confidence in a vehicle's learned consumption ([LearnedConsumption.confidence]). */
enum class LearningConfidence { NONE, LOW, MEDIUM, HIGH }

/**
 * One stretch between two reliable battery levels, reported by the SoC estimator when the second level arrives.
 *
 * @param predictedKwh energy the model expected for the stretch (current vehicle profile, learned factor included).
 * @param unseenMs time the car may have moved without GPS: the prediction misses that driving.
 */
data class EnergySegment(
    val start: BatteryState,
    val end: BatteryState,
    val predictedKwh: Double,
    val km: Double,
    val unseenMs: Long,
    /** Seconds spent moving over [km], 0 when unknown (gives the average speed of the window). */
    val driveS: Double = 0.0,
    /** The same prediction without any learned correction, when the producer knows it. */
    val rawPredictedKwh: Double? = null,
)

/** Weather while a window was driven, for the calibration bands. */
data class WindowWeather(val tempC: Double?, val wet: Boolean)

/** The voltage × current meter as it stands: energy since its last reset, and the current's sign once known. */
data class PackMeter(val energy: PolarityEnergy, val sign: CurrentSign)

/**
 * Energy a window took from the battery by the meter, over the model's for the same segments. Added up segment by
 * segment: the meter restarts with trips.
 */
private class MeteredWindow {
    private var last: PolarityEnergy? = null
    private var sign = CurrentSign.UNKNOWN
    private var rawKwh = 0.0
    private var modelKwh = 0.0
    private var varianceKwh2 = 0.0
    private var driveS = 0.0
    private var missedS = 0.0
    private var startKnown = false

    /** A window opens; [now] is the meter at its start, null when it was not read then. */
    fun restart(now: PackMeter?) {
        last = now?.energy
        startKnown = now != null
        rawKwh = 0.0
        modelKwh = 0.0
        varianceKwh2 = 0.0
        driveS = 0.0
        missedS = 0.0
    }

    fun add(now: PackMeter?, segmentDriveS: Double, segmentModelKwh: Double) {
        val energy = now?.energy
        if (!startKnown) {
            driveS += segmentDriveS
            missedS += segmentDriveS
            last = energy
            startKnown = energy != null
            return
        }
        // Less time than before: restarted in between, only what it counted since is known.
        val from = last?.takeIf { energy != null && energy.coveredS + energy.gapS >= it.coveredS + it.gapS } ?: ZERO
        if (now != null && now.sign != CurrentSign.UNKNOWN) sign = now.sign
        driveS += segmentDriveS
        val covered = if (energy == null) 0.0 else energy.coveredS - from.coveredS
        val missed = segmentDriveS - covered
        if (missed > READ_SKEW_S) missedS += missed
        if (energy != null) {
            modelKwh += segmentModelKwh
            rawKwh += (energy.positiveKwh - energy.negativeKwh) - (from.positiveKwh - from.negativeKwh)
            varianceKwh2 += energy.sigmaKwh * energy.sigmaKwh - from.sigmaKwh * from.sigmaKwh
        }
        last = energy
        startKnown = energy != null
    }

    /** Measured over modelled energy, or null when the meter missed driving, is too coarse, or its sign is unknown. */
    fun energyRatio(): Double? {
        val used = when (sign) {
            CurrentSign.DISCHARGE_POSITIVE -> rawKwh
            CurrentSign.DISCHARGE_NEGATIVE -> -rawKwh
            CurrentSign.UNKNOWN -> return null
        }
        val complete = driveS > 0 && missedS <= driveS * MAX_MISSED_SHARE
        val precise = varianceKwh2 <= used * used * MAX_SIGMA_SHARE * MAX_SIGMA_SHARE
        return if (complete && precise && modelKwh > 0) (used / modelKwh).takeIf { it > 0 } else null
    }

    private companion object {
        val ZERO = PolarityEnergy(0.0, 0.0, 0.0, 0.0, 0.0)

        /** The level and the last power sample are read a few seconds apart. */
        const val READ_SKEW_S = 5.0
        const val MAX_MISSED_SHARE = 0.05
        const val MAX_SIGMA_SHARE = 0.05
    }
}

/**
 * Cautious learning of the real consumption (ALPHA3_PLAN.md A3-3). Segments are summed into a window from one
 * reliable level to a later one; the window becomes a sample once it covers [MIN_WINDOW_KM] and [MIN_DROP_POINTS] of
 * battery, so the rounding of a typed or OBD2 level (about 1 point) weighs little. The window is dropped when the car
 * charged (the level rose), when it may have driven unseen, or when a level is not reliable. Each window becomes a
 * [CalibrationSample] (ratio to the raw model, average speed, weather); the factor is the robust, shrunk median of
 * the samples ([EnergyCalibration]), moves by at most [MAX_STEP] per window and stays within
 * [MIN_FACTOR]..[MAX_FACTOR]: one odd trip (towing, snow, a wrong typed level) cannot swing the estimates. The energy
 * of a stretch is counted as the range counts it ([RangeEstimator.energyKwh]), so a measured energy or a SoH is never
 * applied twice. With the [meter] (OBD2 voltage × current), the energy really used is told apart from how fast the
 * level fell for it, which depends on the battery's temperature ([EnergyCalibration.levelFactor]).
 * The app applies the learned factors to the energy model, so predictions arrive with them already in.
 *
 * Calibration exclusions (docs/volt/ENERGY_MODEL.md §6): a window only ever compares the energy really used with the
 * model's energy **for the distance GPS saw driven**, never with a trip prediction, so a cancelled navigation or a
 * changed destination cannot bias it. A window is dropped when: a level is not reliable (estimate, simulator,
 * unchecked); the car charged; one stretch was driven more than [MAX_UNSEEN_MS] without GPS, or GPS missed more than
 * [MAX_UNSEEN_SHARE] of the window's time (many short gaps); the ratio is absurd. Windows live in memory only: a
 * process kill ends the open window (the first level after a restart starts a new one, [SocEstimator.anchor]).
 */
class ConsumptionLearner(
    private val capacityKwh: () -> Double,
    private val weather: () -> WindowWeather? = { null },
    private val meter: () -> PackMeter? = { null },
    private val onLearned: (LearnedConsumption) -> Unit,
) {
    private var windowStart: BatteryState? = null
    private var lastEnd: BatteryState? = null

    /** The lowest level of the window: an adapter reads a charge as many small rises, often ending under its start. */
    private var lowestSoc = Double.POSITIVE_INFINITY
    private var predictedKwh = 0.0
    private var rawKwh = 0.0
    private var km = 0.0
    private var driveS = 0.0
    private var measuredOnly = true
    private var unseenMs = 0L
    private val metered = MeteredWindow()
    private var packTempKm = 0.0
    private var packTempSum = 0.0

    /** The current knowledge; set when the vehicle changes. */
    var learned: LearnedConsumption = LearnedConsumption()

    @Synchronized
    fun reset(knowledge: LearnedConsumption) {
        learned = knowledge
        windowStart = null
    }

    /** Feeds one segment; publishes through [onLearned] when the knowledge changes. */
    @Synchronized
    fun onSegment(segment: EnergySegment) {
        val start = windowStart
        val follows = start != null && lastEnd?.timestampMs == segment.start.timestampMs
        when {
            !reliable(segment.start) || !reliable(segment.end) -> {
                restart(if (reliable(segment.end)) segment.end else null)
                return
            }

            // Charged, or driven without GPS: the stretch says nothing about consumption.
            segment.end.socPercent > lowest(segment, follows) + CHARGE_TOLERANCE_POINTS ||
                segment.unseenMs > MAX_UNSEEN_MS -> {
                restart(segment.end)
                return
            }

            // Not the continuation of the window (a level was missed): start over from this segment.
            !follows -> restart(
                segment.start,
                meterNow = null,
            )
        }
        lastEnd = segment.end
        lowestSoc = minOf(lowestSoc, segment.end.socPercent)
        val segmentRawKwh = segment.rawPredictedKwh ?: (segment.predictedKwh / learned.effectiveFactor)
        metered.add(meter(), segment.driveS, segmentRawKwh)
        notePackTemp(segment)
        predictedKwh += segment.predictedKwh
        rawKwh += segmentRawKwh
        km += segment.km
        driveS += segment.driveS
        unseenMs += segment.unseenMs
        measuredOnly = measuredOnly && measured(segment.start) && measured(segment.end)
        val first = windowStart ?: return
        val drop = first.socPercent - segment.end.socPercent
        if (!windowComplete(drop)) return
        // Ends counted differently, or GPS missed too much: the window teaches nothing.
        val observedKwh = observedKwh(first, segment.end)?.takeIf { trackedEnough(first, segment.end) }
            ?: return restart(segment.end)
        // The prediction used the factor applied at the time: the sample compares with the raw model.
        learn(observedKwh / rawKwh, km, measuredOnly)
        restart(segment.end)
    }

    private fun notePackTemp(segment: EnergySegment) {
        val temp = segment.end.packTempReadingC ?: segment.end.batteryTempC ?: return
        packTempKm += segment.km
        packTempSum += temp * segment.km
    }

    /** GPS saw enough of the window: otherwise the prediction misses driving the battery paid for. */
    private fun trackedEnough(first: BatteryState, end: BatteryState): Boolean {
        val elapsedMs = end.timestampMs - first.timestampMs
        return elapsedMs > 0 && unseenMs <= elapsedMs * MAX_UNSEEN_SHARE
    }

    private fun windowComplete(dropPoints: Double) =
        km >= MIN_WINDOW_KM && dropPoints >= MIN_DROP_POINTS && predictedKwh > 0

    /**
     * Energy used between two levels, in the same kWh as the range ([RangeEstimator.energyKwh], i.e.
     * [fr.hexoria.volt.ev.BatteryCapacity]): a checked energy, or level × effective capacity. Null when the two ends
     * are not counted the same way: mixing a measured end with a computed one would count ageing on one side only.
     */
    private fun observedKwh(start: BatteryState, end: BatteryState): Double? {
        val (startKwh, startBasis) = RangeEstimator.energyKwh(start, capacityKwh())
        val (endKwh, endBasis) = RangeEstimator.energyKwh(end, capacityKwh())
        return if (startBasis == endBasis) startKwh - endKwh else null
    }

    private fun learn(ratio: Double, windowKm: Double, measuredWindow: Boolean) {
        // A ratio this far off is a wrong level or a car that charged unseen, not consumption.
        if (ratio !in MIN_RATIO..MAX_RATIO) return
        val now = weather()
        val sample = CalibrationSample(
            ratio = ratio,
            km = windowKm,
            speedKmh = if (driveS > 0) windowKm / driveS * S_PER_H else Double.NaN,
            tempC = now?.tempC,
            wet = now?.wet == true,
            measured = measuredWindow,
            energyRatio = metered.energyRatio()?.takeIf { it in MIN_RATIO..MAX_RATIO },
            packTempC = if (packTempKm > 0) packTempSum / packTempKm else null,
        )
        val samples = (learned.samples + sample).takeLast(MAX_SAMPLES)
        val kept = EnergyCalibration.inliers(learned.consumptionOf(samples))
        // An outlier is kept in the history (it may be the first of a real change) but moves nothing now.
        val target = EnergyCalibration.globalFactor(kept)
        val factor = target.coerceIn(
            before(samples) - MAX_STEP,
            before(samples) + MAX_STEP,
        ).coerceIn(MIN_FACTOR, MAX_FACTOR)
        learned = learned.copy(
            factor = factor,
            trips = learned.trips + 1,
            km = learned.km + windowKm,
            measured = (learned.trips == 0 || learned.measured) && measuredWindow,
            samples = samples,
            earlier = learned.earlier.takeLast(MAX_SAMPLES - samples.size),
        )
        onLearned(learned)
    }

    /**
     * The factor the step is counted from: the current one, except with the first window measured apart. What a cold
     * battery added to the older windows then moves to the level factor at once, or it would count twice meanwhile.
     */
    private fun before(samples: List<CalibrationSample>): Double {
        val before = learned.earlier + learned.samples
        val firstSplit = samples.last().energyRatio != null && before.none { it.energyRatio != null }
        if (!firstSplit || learned.samples.isEmpty()) return learned.factor
        val old = learned.consumptionOf(samples).dropLast(1)
        return EnergyCalibration.globalFactor(EnergyCalibration.inliers(old))
    }

    private fun lowest(segment: EnergySegment, follows: Boolean) =
        if (follows) minOf(segment.start.socPercent, lowestSoc) else segment.start.socPercent

    private fun restart(from: BatteryState?, meterNow: PackMeter? = meter()) {
        metered.restart(meterNow)
        packTempKm = 0.0
        packTempSum = 0.0
        windowStart = from
        lastEnd = from
        lowestSoc = from?.socPercent ?: Double.POSITIVE_INFINITY
        predictedKwh = 0.0
        rawKwh = 0.0
        km = 0.0
        driveS = 0.0
        unseenMs = 0L
        measuredOnly = true
    }

    private fun reliable(b: BatteryState) = b.origin != DataOrigin.ESTIMATED && b.origin != DataOrigin.SIMULATED &&
        b.trust != DataTrust.UNVERIFIED && b.trust != DataTrust.ESTIMATED

    private fun measured(b: BatteryState) = b.origin == DataOrigin.MEASURED

    companion object {
        const val MIN_WINDOW_KM = 20.0
        const val MIN_DROP_POINTS = 8.0
        const val CHARGE_TOLERANCE_POINTS = 1.5
        const val MAX_UNSEEN_MS = 5 * 60_000L

        /** Share of a window's time GPS may miss in total (short gaps added up). */
        const val MAX_UNSEEN_SHARE = 0.1
        const val MIN_RATIO = 0.6
        const val MAX_RATIO = 1.6

        /** Largest change of the factor from one window. */
        const val MAX_STEP = 0.15

        /** Windows kept per vehicle: about the last few weeks of driving. */
        const val MAX_SAMPLES = 40
        private const val S_PER_H = 3600.0
        const val MIN_FACTOR = 0.75

        /**
         * Highest factor: ev-database's cold-weather mixed use of a compact EV is about 1.4 × VoltNav's model at
         * 80 km/h (201 against 141 Wh/km for the e-208), and winter highway driving more; 1.6 leaves room for it.
         */
        const val MAX_FACTOR = 1.6
    }
}
