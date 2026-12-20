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

/**
 * A reading of an [ObservedEnergySource]: [netKwh] since the source started, [coverage] of the time measured, and
 * [sigmaKwh] the sampling uncertainty of the integral (null: unknown).
 */
data class ObservedEnergy(val netKwh: Double, val coverage: Double, val sigmaKwh: Double? = null)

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
 * `w = predicted / (predicted + prior)`. The evidence is chosen by its real noise (4.5.3):
 *  - a measured SoC read to the hundredth (no reading error, and steps under [FINE_STEP_POINTS] seen: the e-208's
 *    OBD2 level, not a Kona's half points nor a typed level): its drop, prior [DENSE_SOC_PRIOR_KWH]. The arrival
 *    is in points, so the capacity mostly cancels out (drop × kWh per point / predicted, then back to points; only
 *    the prior's share keeps it): a wrong capacity hardly biases it, which the energy meter cannot say;
 *  - otherwise the energy meter when its sampling uncertainty is small ([MAX_METER_SIGMA_SHARE] of what it counted),
 *    prior [METER_PRIOR_KWH];
 *  - otherwise whole-percent or typed SoC readings, prior [SOC_PRIOR_KWH] (±1 point on a short stretch is noise).
 * Driver stops are never touched here: when the prudent arrival falls below the reserve, the app's existing alerts and
 * replanning take over.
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
    private var denseSoc = false
    private var fineSteps = false

    // Coarse levels read often (whole or half points polled every few seconds, Kona): the first and the latest level
    // change of the window, with the energy still to drive then. A change is when the true level crossed a step, so
    // two changes give an exact drop; the window start does not (it falls anywhere inside a step), and comparing with
    // it made the arrival jump by points at each step (Kona at the simulator, 20/12). Readings sparser than the steps
    // (a typed level, each reading a new value) keep the drop from the window start.
    private var sampledWithinSteps = false
    private var edgeSoc0 = Double.NaN
    private var edgeRemaining0 = Double.NaN
    private var edgeSoc = Double.NaN
    private var edgeRemaining = Double.NaN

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
        denseSoc = false
        fineSteps = false
        clearEdges()
    }

    private fun clearEdges() {
        sampledWithinSteps = false
        edgeSoc0 = Double.NaN
        edgeRemaining0 = Double.NaN
        edgeSoc = Double.NaN
        edgeRemaining = Double.NaN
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
        noteReading(socPercent, remainingKwh, kwhPerPoint, socErrorPoints)
        val meterUsed = meterUsedKwh()
        val fromMeter = meterUsed != null
        val (windowObserved, windowPredicted) = windowEvidence(meterUsed, socPercent, remainingKwh, kwhPerPoint)
        val observed = closedObserved + windowObserved
        val predicted = closedPredicted + windowPredicted
        val prior = when {
            fromMeter -> METER_PRIOR_KWH
            denseSoc -> DENSE_SOC_PRIOR_KWH
            else -> SOC_PRIOR_KWH
        }
        val ratio = ratio(observed, predicted, prior)
        // The level is true when it was read changing, not later: between two changes (or for a typed level held for
        // kilometres) the car keeps using energy the level does not show yet. The arrival is counted from the last
        // change, with the energy that was still to drive then, so it neither drifts up nor wanders between readings.
        val (anchorSoc, anchorRemaining) = when {
            fromMeter -> socPercent to remainingKwh
            edgeSoc.isFinite() -> edgeSoc to edgeRemaining
            else -> startSoc to startRemainingKwh
        }
        val ahead = anchorRemaining.coerceAtLeast(0.0) * ratio
        val central = anchorSoc - ahead / kwhPerPoint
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
    private fun noteReading(socPercent: Double, remainingKwh: Double, kwhPerPoint: Double, socErrorPoints: Double) {
        if (lastSoc.isFinite()) {
            val step = kotlin.math.abs(socPercent - lastSoc)
            if (step > 0.0 && step < FINE_STEP_POINTS) fineSteps = true
        }
        denseSoc = socErrorPoints <= 0.0 && fineSteps
        val opened = updateWindow(socPercent, remainingKwh, kwhPerPoint)
        if (!opened && lastSoc.isFinite()) {
            if (socPercent != lastSoc) onLevelChange(socPercent, remainingKwh) else sampledWithinSteps = true
        }
        lastRemainingKwh = remainingKwh
        lastSoc = socPercent
    }

    /** Energy used and predicted in the open window, from the best evidence (see the class doc). */
    private fun windowEvidence(meterUsed: Double?, soc: Double, remaining: Double, kwhPerPoint: Double) = when {
        meterUsed != null -> meterUsed to (startRemainingKwh - remaining)

        // A fine level is exact at the window start, but it is read every 10 s while the route advances at every
        // reading: compared with the prediction at its own last change, not the current one (a 10 s sawtooth else).
        denseSoc -> if (edgeSoc.isFinite()) {
            (startSoc - edgeSoc) * kwhPerPoint to (startRemainingKwh - edgeRemaining)
        } else {
            0.0 to 0.0
        }

        !sampledWithinSteps -> (startSoc - soc) * kwhPerPoint to (startRemainingKwh - remaining)

        else -> edgeEvidence(kwhPerPoint)
    }

    private fun onLevelChange(socPercent: Double, remainingKwh: Double) {
        if (!edgeSoc0.isFinite()) {
            edgeSoc0 = socPercent
            edgeRemaining0 = remainingKwh
        }
        edgeSoc = socPercent
        edgeRemaining = remainingKwh
    }

    /** Drop and prediction between the first and the latest level change of the window; nothing before two. */
    private fun edgeEvidence(kwhPerPoint: Double): Pair<Double, Double> =
        if (edgeSoc0.isFinite() && edgeSoc != edgeSoc0) {
            (edgeSoc0 - edgeSoc) * kwhPerPoint to (edgeRemaining0 - edgeRemaining)
        } else {
            0.0 to 0.0
        }

    /** @return true when a new window was opened by this reading. */
    private fun updateWindow(socPercent: Double, remainingKwh: Double, kwhPerPoint: Double): Boolean {
        val newRoute = routeChangePending || otherRoute(socPercent, remainingKwh, kwhPerPoint)
        routeChangePending = false
        val charged = startSoc.isFinite() && socPercent > startSoc + CHARGE_POINTS
        if (!startSoc.isFinite() || newRoute || charged) {
            val closeAt = if (lastSoc.isFinite()) lastSoc else socPercent
            if (startSoc.isFinite() && !charged) closeWindow(closeAt, kwhPerPoint)
            openWindow(socPercent, remainingKwh)
            return true
        } else if (startMeterKwh == null && usableMeter() != null) {
            // The meter became usable mid-window (current sign established, enough coverage): the stretch so far is
            // closed on the SoC drop, the meter counts from here.
            lastRemainingKwh = remainingKwh
            closeWindow(socPercent, kwhPerPoint)
            openWindow(socPercent, remainingKwh)
            return true
        }
        return false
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
        clearEdges()
        startSoc = socPercent
        startRemainingKwh = remainingKwh
        startMeterKwh = usableMeter()?.netKwh
    }

    /** The meter, unless a dense measured SoC is the better evidence or its own sampling is too coarse. */
    private fun usableMeter(): ObservedEnergy? {
        if (denseSoc) return null
        return meter?.observed()?.takeIf { m ->
            m.coverage >= MIN_COVERAGE &&
                (
                    m.sigmaKwh == null ||
                        m.sigmaKwh <= MAX_METER_SIGMA_SHARE * kotlin.math.abs(m.netKwh) + METER_SIGMA_FLOOR_KWH
                    )
        }
    }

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
        val (observed, predicted) = windowEvidence(meterUsedKwh(), socNow, lastRemainingKwh, kwhPerPoint)
        if (predicted > MIN_PREDICTED_KWH) {
            closedPredicted += predicted
            closedObserved += observed
        }
    }

    companion object {
        const val SOC_PRIOR_KWH = 2.0
        const val METER_PRIOR_KWH = 0.5

        /** OBD2 SoC to 1/512 of a point, every 10 s: the drop of the first kilometres is already reliable. */
        const val DENSE_SOC_PRIOR_KWH = 0.5

        /** A level that moved by less than this between two readings is read finer than half points. */
        const val FINE_STEP_POINTS = 0.25

        /**
         * The meter is used only when its sampling uncertainty is under 10 % of what it counted (plus a small floor
         * at the start): at the 20 s period of the Alpha 4 e-208 profile it was about 15 % (19/12/2026 trip).
         */
        const val MAX_METER_SIGMA_SHARE = 0.10
        const val METER_SIGMA_FLOOR_KWH = 0.05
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
