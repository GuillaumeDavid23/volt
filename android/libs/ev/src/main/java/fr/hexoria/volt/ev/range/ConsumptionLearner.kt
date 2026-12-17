package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import kotlin.math.min

/**
 * What VoltNav learned about one vehicle's real consumption: a factor applied to the model's figure (1.0 = the model
 * is right), with how much driving it rests on. Stored with the garage vehicle.
 *
 * @param measured true when every trip behind it started and ended on OBD2 levels; typed levels make it an estimate.
 */
data class LearnedConsumption(
    val factor: Double = 1.0,
    val trips: Int = 0,
    val km: Double = 0.0,
    val measured: Boolean = false,
) {
    /** Whether the factor rests on enough driving to change estimates. */
    val active: Boolean get() = trips >= MIN_TRIPS && km >= MIN_KM

    /** The factor to apply: 1.0 until [active]. */
    val effectiveFactor: Double get() = if (active) factor else 1.0

    companion object {
        const val MIN_TRIPS = 2
        const val MIN_KM = 40.0
    }
}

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
)

/**
 * Cautious learning of the real consumption (ALPHA3_PLAN.md A3-3). Segments are summed into a window from one
 * reliable level to a later one; the window becomes a sample once it covers [MIN_WINDOW_KM] and [MIN_DROP_POINTS] of
 * battery, so the rounding of a typed or OBD2 level (about 1 point) weighs little. The window is dropped when the car
 * charged (the level rose), when it may have driven unseen, or when a level is not reliable. A sample moves the factor
 * by at most [MAX_WEIGHT] of the observed gap, and the factor stays within [MIN_FACTOR]..[MAX_FACTOR]: one odd trip
 * (towing, snow, a wrong typed level) cannot swing the estimates. The energy of a stretch is counted as the range
 * counts it ([RangeEstimator.energyKwh]), so a measured energy or a SoH is never applied twice. The app applies [LearnedConsumption.effectiveFactor]
 * to the energy model, so predictions arrive with that factor already in.
 */
class ConsumptionLearner(private val capacityKwh: () -> Double, private val onLearned: (LearnedConsumption) -> Unit) {
    private var windowStart: BatteryState? = null
    private var lastEnd: BatteryState? = null
    private var predictedKwh = 0.0
    private var km = 0.0
    private var measuredOnly = true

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
        when {
            !reliable(segment.start) || !reliable(segment.end) -> {
                restart(if (reliable(segment.end)) segment.end else null)
                return
            }

            // Charged, or driven without GPS: the stretch says nothing about consumption.
            segment.end.socPercent > segment.start.socPercent + CHARGE_TOLERANCE_POINTS ||
                segment.unseenMs > MAX_UNSEEN_MS -> {
                restart(segment.end)
                return
            }

            // Not the continuation of the window (a level was missed): start over from this segment.
            start == null || lastEnd?.timestampMs != segment.start.timestampMs -> restart(segment.start)
        }
        lastEnd = segment.end
        predictedKwh += segment.predictedKwh
        km += segment.km
        measuredOnly = measuredOnly && measured(segment.start) && measured(segment.end)
        val first = windowStart ?: return
        val drop = first.socPercent - segment.end.socPercent
        if (!windowComplete(drop)) return
        val observedKwh = observedKwh(first, segment.end) ?: return restart(segment.end)
        // The prediction used the factor applied at the time; compare with the learned one.
        val expected = predictedKwh / learned.effectiveFactor * learned.factor
        learn(observedKwh / expected, km, measuredOnly)
        restart(segment.end)
    }

    private fun windowComplete(dropPoints: Double) =
        km >= MIN_WINDOW_KM && dropPoints >= MIN_DROP_POINTS && predictedKwh > 0

    /**
     * Energy used between two levels, in the same kWh as the range ([RangeEstimator.energyKwh]): a measured energy, or
     * level × capacity (× SoH). Null when the two ends are not counted the same way: mixing a measured end with a
     * computed one would count the battery's ageing on one side only.
     */
    private fun observedKwh(start: BatteryState, end: BatteryState): Double? {
        val (startKwh, startBasis) = RangeEstimator.energyKwh(start, capacityKwh())
        val (endKwh, endBasis) = RangeEstimator.energyKwh(end, capacityKwh())
        return if (startBasis == endBasis) startKwh - endKwh else null
    }

    private fun learn(ratio: Double, windowKm: Double, measuredWindow: Boolean) {
        // A ratio this far off is a wrong level or a car that charged unseen, not consumption.
        if (ratio !in MIN_RATIO..MAX_RATIO) return
        val weight = min(MAX_WEIGHT, windowKm / WEIGHT_KM)
        val factor = (learned.factor * (1 + weight * (ratio - 1))).coerceIn(MIN_FACTOR, MAX_FACTOR)
        learned = LearnedConsumption(
            factor = factor,
            trips = learned.trips + 1,
            km = learned.km + windowKm,
            measured = (learned.trips == 0 || learned.measured) && measuredWindow,
        )
        onLearned(learned)
    }

    private fun restart(from: BatteryState?) {
        windowStart = from
        lastEnd = from
        predictedKwh = 0.0
        km = 0.0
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
        const val MIN_RATIO = 0.6
        const val MAX_RATIO = 1.6
        const val MAX_WEIGHT = 0.3
        const val WEIGHT_KM = 300.0
        const val MIN_FACTOR = 0.75

        /**
         * Highest factor: ev-database's cold-weather mixed use of a compact EV is about 1.4 × VoltNav's model at
         * 80 km/h (201 against 141 Wh/km for the e-208), and winter highway driving more; 1.6 leaves room for it.
         */
        const val MAX_FACTOR = 1.6
    }
}
