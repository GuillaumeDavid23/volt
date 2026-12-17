package fr.hexoria.volt.ev.energy

import kotlin.math.sqrt

/**
 * Energy really used since a moment, from a source finer than the SoC (the OBD2 meter integrating voltage × current,
 * `obd/MeasuredEnergy.kt`, plugged in by [MeasuredEnergySource]). Hook for the in-trip correction: while no source
 * answers (none plugged in, current sign unknown, too many gaps), the SoC drop is used.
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
    private var lastSoc = Double.NaN
    private var routeChangePending = false

    /**
     * The route changed (another destination, a stop added or removed, a reroute): the next reading closes the window
     * on the old route and opens one on the new. Without it a shorter new route would look like kilometres driven.
     */
    @Synchronized
    fun routeChanged() {
        routeChangePending = true
    }

    @Synchronized
    fun reset() {
        lastSoc = Double.NaN
        routeChangePending = false
        startSoc = Double.NaN
        startRemainingKwh = Double.NaN
        startMeterKwh = null
        lastRemainingKwh = Double.NaN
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
        updateWindow(socPercent, remainingKwh, kwhPerPoint)
        lastRemainingKwh = remainingKwh
        lastSoc = socPercent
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

    /**
     * A new window on the first reading, a new route or a charge; a switch to the meter once it answers. A new route
     * is announced ([routeChanged]) or seen: the energy left grew, or fell by far more than the battery lost since the
     * last reading (a closer destination). The old window is closed at the last reading on the old route.
     */
    private fun updateWindow(socPercent: Double, remainingKwh: Double, kwhPerPoint: Double) {
        val newRoute = routeChangePending || otherRoute(socPercent, remainingKwh, kwhPerPoint)
        routeChangePending = false
        val charged = startSoc.isFinite() && socPercent > startSoc + CHARGE_POINTS
        if (!startSoc.isFinite() || newRoute || charged) {
            val closeAt = if (lastSoc.isFinite()) lastSoc else socPercent
            if (startSoc.isFinite() && !charged) closeWindow(closeAt, kwhPerPoint)
            openWindow(socPercent, remainingKwh)
        } else if (startMeterKwh == null && usableMeter() != null) {
            // The meter became usable mid-window (current sign established, enough coverage): the stretch so far is
            // closed on the SoC drop, the meter counts from here.
            lastRemainingKwh = remainingKwh
            closeWindow(socPercent, kwhPerPoint)
            openWindow(socPercent, remainingKwh)
        }
    }

    /** The energy left grew, or fell by far more than the battery lost since the last reading. */
    private fun otherRoute(socPercent: Double, remainingKwh: Double, kwhPerPoint: Double): Boolean {
        if (!lastRemainingKwh.isFinite()) return false
        val longer = remainingKwh > lastRemainingKwh + NEW_ROUTE_KWH
        val socDropKwh = if (lastSoc.isFinite()) ((lastSoc - socPercent) * kwhPerPoint).coerceAtLeast(0.0) else 0.0
        val shorter = remainingKwh < lastRemainingKwh - maxOf(SHORTER_ROUTE_KWH, SHORTER_ROUTE_FACTOR * socDropKwh)
        return longer || shorter
    }

    private fun openWindow(socPercent: Double, remainingKwh: Double) {
        startSoc = socPercent
        startRemainingKwh = remainingKwh
        startMeterKwh = usableMeter()?.netKwh
    }

    private fun usableMeter(): ObservedEnergy? = meter?.observed()?.takeIf { it.coverage >= MIN_COVERAGE }

    /** Energy the meter counted since the window started, when it covers enough of the time. */
    private fun meterUsedKwh(): Double? {
        val start = startMeterKwh ?: return null
        val now = usableMeter() ?: return null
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
            closedObserved += meterUsedKwh() ?: ((startSoc - socNow) * kwhPerPoint)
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

        /**
         * The energy still to drive fell by more than this and more than [SHORTER_ROUTE_FACTOR] times what the battery
         * lost since the last reading: another, shorter route, not driving (readings come every few seconds).
         */
        const val SHORTER_ROUTE_KWH = 2.0
        const val SHORTER_ROUTE_FACTOR = 3.0
        const val CHARGE_POINTS = 1.5
    }
}
