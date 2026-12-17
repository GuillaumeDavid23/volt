package fr.hexoria.volt.ev.energy

import kotlin.math.sqrt

/**
 * Energy really used since a moment, from a source finer than the SoC (the OBD2 meter integrating voltage × current,
 * `obd/MeasuredEnergy.kt`). Hook for the in-trip correction: until a source is plugged in, the SoC drop is used.
 */
fun interface ObservedEnergySource {
    /**
     * Net energy used (traction minus regeneration) since the source started, in kWh, and how much of the elapsed
     * time the measures cover (0..1); null when nothing usable. Gaps are never extrapolated by the source.
     */
    fun observed(): ObservedEnergy?
}

/** A reading of an [ObservedEnergySource]: [netKwh] since the source started, [coverage] of the time measured. */
data class ObservedEnergy(val netKwh: Double, val coverage: Double)

/**
 * In-trip correction of the arrival estimate.
 *
 * @param ratio observed over predicted consumption since the start of the trip, shrunk towards 1.
 * @param observedKwh / [predictedKwh] energy really used and the energy the model expected for the same stretch.
 * @param belowReserve the prudent arrival falls under the reserve: the existing charge alerts / replanning apply.
 */
data class InTripEstimate(
    val centralArrivalSocPercent: Double,
    val prudentArrivalSocPercent: Double,
    val ratio: Double,
    val observedKwh: Double,
    val predictedKwh: Double,
    val fromMeter: Boolean,
    val belowReserve: Boolean,
)

/**
 * Compares, while driving, what the battery really lost with what the model expected for the distance covered, and
 * re-estimates the arrival (docs/volt/ENERGY_MODEL.md §5). Fed with the predicted energy still to drive at each
 * reading, so it works with any route source; a jump up of that figure (new route) or of the SoC (charge) starts a
 * new window, and closed windows are kept for the ratio.
 *
 * The ratio moves only as evidence accumulates: `1 + (observed / predicted − 1) × w`, with
 * `w = predicted / (predicted + prior)`; the prior is [SOC_PRIOR_KWH] with whole-percent SoC readings (±1 point on a
 * short stretch is noise) and [METER_PRIOR_KWH] with the energy meter. Driver stops are never touched here: when the
 * prudent arrival falls below the reserve, the app's existing alerts and replanning take over.
 *
 * @param baseShare model uncertainty before any evidence (from [EnergyUncertainty]).
 */
class InTripEnergy(
    private val reservePercent: Double,
    private val baseShare: Double = EnergyUncertainty.PUBLISHED_PARAMS,
    @Volatile var meter: ObservedEnergySource? = null,
) {
    private var startSoc = Double.NaN
    private var startRemainingKwh = Double.NaN
    private var startMeterKwh: Double? = null
    private var lastRemainingKwh = Double.NaN
    private var closedObserved = 0.0
    private var closedPredicted = 0.0

    @Synchronized
    fun reset() {
        startSoc = Double.NaN
        closedObserved = 0.0
        closedPredicted = 0.0
    }

    /**
     * One battery reading [socPercent] while [remainingKwh] (model, central, without in-trip correction) is still to
     * drive. [socErrorPoints] is the reading's own uncertainty (0 for OBD2, a few points typed).
     */
    @Synchronized
    fun observe(
        socPercent: Double,
        remainingKwh: Double,
        kwhPerPoint: Double,
        socErrorPoints: Double,
    ): InTripEstimate? {
        if (!socPercent.isFinite() || !remainingKwh.isFinite() || !(kwhPerPoint > 0)) return null
        val newRoute = lastRemainingKwh.isFinite() && remainingKwh > lastRemainingKwh + NEW_ROUTE_KWH
        val charged = startSoc.isFinite() && socPercent > startSoc + CHARGE_POINTS
        if (!startSoc.isFinite() || newRoute || charged) {
            if (startSoc.isFinite() && !charged) closeWindow(socPercent, kwhPerPoint)
            startSoc = socPercent
            startRemainingKwh = remainingKwh
            startMeterKwh = meter?.observed()?.takeIf { it.coverage >= MIN_COVERAGE }?.netKwh
        }
        lastRemainingKwh = remainingKwh
        val meterUsed = meterUsedKwh()
        val fromMeter = meterUsed != null
        val observed = closedObserved + (meterUsed ?: ((startSoc - socPercent) * kwhPerPoint))
        val predicted = closedPredicted + (startRemainingKwh - remainingKwh)
        val prior = if (fromMeter) METER_PRIOR_KWH else SOC_PRIOR_KWH
        val ratio = ratio(observed, predicted, prior)
        val ahead = remainingKwh.coerceAtLeast(0.0) * ratio
        val central = socPercent - ahead / kwhPerPoint
        // Evidence narrows the model part of the uncertainty, never below the floor.
        val share = (baseShare * sqrt(prior / (prior + predicted.coerceAtLeast(0.0)))).coerceAtLeast(MIN_SHARE)
        val prudent = central - (ahead * share) / kwhPerPoint - socErrorPoints
        return InTripEstimate(central, prudent, ratio, observed, predicted, fromMeter, prudent < reservePercent)
    }

    /** Energy the meter counted since the window started, when it covers enough of the time. */
    private fun meterUsedKwh(): Double? {
        val start = startMeterKwh ?: return null
        val now = meter?.observed()?.takeIf { it.coverage >= MIN_COVERAGE } ?: return null
        return now.netKwh - start
    }

    private fun ratio(observed: Double, predicted: Double, prior: Double): Double {
        if (predicted <= MIN_PREDICTED_KWH) return 1.0
        val w = predicted / (predicted + prior)
        return (1 + (observed / predicted - 1) * w).coerceIn(MIN_RATIO, MAX_RATIO)
    }

    private fun closeWindow(socNow: Double, kwhPerPoint: Double) {
        val predicted = startRemainingKwh - lastRemainingKwh
        if (predicted > MIN_PREDICTED_KWH) {
            closedPredicted += predicted
            closedObserved += (startSoc - socNow) * kwhPerPoint
        }
    }

    companion object {
        const val SOC_PRIOR_KWH = 2.0
        const val METER_PRIOR_KWH = 0.5
        const val MIN_PREDICTED_KWH = 0.2
        const val MIN_RATIO = 0.7
        const val MAX_RATIO = 1.8
        const val MIN_SHARE = 0.04
        const val MIN_COVERAGE = 0.8

        /** The energy still to drive grew by more than this: another route (reroute, stop added). */
        const val NEW_ROUTE_KWH = 0.5
        const val CHARGE_POINTS = 1.5
    }
}
