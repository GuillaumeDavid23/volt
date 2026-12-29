package fr.hexoria.volt.ev.energy

import kotlin.math.exp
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
    /** What the model alone still expects, and the energy of one point: with them a trip can be replayed. */
    val remainingKwh: Double? = null,
    val kwhPerPoint: Double? = null,
)

/**
 * Compares, while driving, what the battery really lost with what the model expected for the distance covered, and
 * re-estimates the arrival (docs/volt/ENERGY_MODEL.md §5). Fed with the predicted energy still to drive at each
 * reading, so it works with any route source; a jump up of that figure (new route) or of the SoC (charge) starts a
 * new window, and closed windows are kept for the ratio: what the car used before a charge still counts after it.
 *
 * What the level says is split between three causes by their expected size (Alpha 6, ENERGY_MODEL.md §5):
 *  - a lasting bias of the prediction ([BIAS_SIGMA] of it): the only part extrapolated to the rest of the route, less
 *    so when the road ahead is not the kind already driven ([likeness]: town, road, expressway, motorway);
 *  - local ups and downs ([LOCAL_SIGMA_KWH] per square root of kWh): they are in the battery, they do not repeat;
 *  - the gauge itself ([gauge]): a displayed level may fall too slowly in the first kilometres and catch up later. How
 *    much is a property of each car, learned on it ([GaugeBehaviour]), not of the model nor of VoltNav. What it hides
 *    is still taken off the arrival, instead of being read as a frugal start. A level falling faster than predicted
 *    is not put down to the gauge unless this car's own trips showed it: the driver would learn of a real loss late.
 *
 * The evidence is chosen by its real noise (4.5.3):
 *  - a measured SoC read to the hundredth (no reading error, and steps under [FINE_STEP_POINTS] seen: the e-208's
 *    OBD2 level, not a Kona's half points nor a typed level): its drop. The arrival is in points, so the capacity
 *    mostly cancels out: a wrong capacity hardly biases it, which the energy meter cannot say;
 *  - otherwise the energy meter when its sampling uncertainty is small ([MAX_METER_SIGMA_SHARE] of what it counted),
 *    which has no gauge lag;
 *  - otherwise whole-percent or typed SoC readings, with [COARSE_READING_POINTS] more noise.
 * Driver stops are never touched here: when the prudent arrival falls below the reserve, the app's existing alerts and
 * replanning take over.
 *
 * @param baseShare model uncertainty before any evidence (from [EnergyUncertainty]).
 */
class InTripEnergy(
    private val reservePercent: Double,
    @Volatile var baseShare: Double = EnergyUncertainty.PUBLISHED_PARAMS,
    @Volatile var meter: ObservedEnergySource? = null,
) {
    /** How far this vehicle's displayed level strays from the energy used after a rest. */
    @Volatile
    var gauge: GaugeBehaviour = GaugeBehaviour()

    private var startSoc = Double.NaN
    private var startRemainingKwh = Double.NaN
    private var startMeterKwh: Double? = null
    private var lastRemainingKwh = Double.NaN
    private var closedObserved = 0.0
    private var closedPredicted = 0.0
    private var lastSoc = Double.NaN

    // The lowest level of the window, and the energy still to drive then: what rises from there was charged.
    private var lowSoc = Double.NaN
    private var lowRemainingKwh = Double.NaN

    /** Energy used and predicted in the window when it was at [lowSoc]: what a charge must not erase. */
    private var lowEvidence = 0.0 to 0.0
    private var chargeAnnounced = false
    private var routeChangePending = false
    private var denseSoc = false
    private var fineSteps = false

    /**
     * Turns the meter's energy into the energy the level counts, which the predictions are in
     * ([fr.hexoria.volt.ev.EnergyConsumptionEstimator.levelFactor]).
     */
    @Volatile
    var levelFactor: Double = 1.0

    /**
     * Whether the car itself says its level. One that is typed, then followed by VoltNav's own model, agrees with that
     * model whatever the car uses: it proves nothing, and the doubt of the preparation stays whole.
     */
    @Volatile
    var measured: Boolean = true

    /** Share of the way driven far under the speed of the route ([JammedRoad]): what it saved is not extended. */
    @Volatile
    var jammedShare: Double = 0.0

    private var heatKwh = 0.0

    /**
     * Heat a cold cabin still needs, counted in the energy still to drive. It comes back after a long pause: known and
     * spent once, it says nothing of the way the car is driven.
     */
    @Synchronized
    fun heatAhead(kwh: Double) {
        val more = kwh - heatKwh
        heatKwh = kwh
        if (more < REHEATED_KWH) return
        expected(more)
        lastRemainingKwh += more
        lowRemainingKwh += more
        edgeRemaining += more
    }

    /** [kwh] used stopped with the heating on, which the followed level counts and the route does not. */
    @Synchronized
    fun stood(kwh: Double) {
        if (!measured) expected(kwh)
    }

    private fun expected(kwh: Double) {
        startRemainingKwh += kwh
        edgeRemaining0 += kwh
    }

    // Predicted energy by kind of road, still ahead: at the window start, at the last reading, and driven so far.
    private var startBands: DoubleArray? = null
    private var lastBands: DoubleArray? = null
    private var drivenBands = DoubleArray(0)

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

    /**
     * The next level typed is the one after a charge, told before it is read. A typed level that rises a little
     * without this corrects the previous one, and what was read on that one is dropped. A measured level, or a rise
     * above [CORRECTION_POINTS], needs no telling.
     */
    @Synchronized
    fun afterCharge() {
        chargeAnnounced = true
    }

    @Synchronized
    fun reset() {
        chargeAnnounced = false
        heatKwh = 0.0
        lastSoc = Double.NaN
        lowSoc = Double.NaN
        lowRemainingKwh = Double.NaN
        routeChangePending = false
        startSoc = Double.NaN
        startRemainingKwh = Double.NaN
        startMeterKwh = null
        lastRemainingKwh = Double.NaN
        closedObserved = 0.0
        closedPredicted = 0.0
        denseSoc = false
        fineSteps = false
        startBands = null
        lastBands = null
        drivenBands = DoubleArray(0)
        clearEdges()
    }

    /** After [reset]: the trip goes on from what [memory] says of its beginning, as a window already closed. */
    @Synchronized
    fun resume(memory: TripMemory) {
        closedObserved = memory.observedKwh
        closedPredicted = memory.predictedKwh
        fineSteps = memory.fineLevel
        drivenBands = memory.bands.toDoubleArray()
    }

    /** What [resume] needs, [trip] being the latest estimate. */
    @Synchronized
    fun memory(target: TripTarget, trip: InTripEstimate, nowMs: Long): TripMemory = TripMemory(
        target,
        nowMs,
        trip.ratio,
        trip.observedKwh,
        trip.predictedKwh,
        fineSteps,
        drivenByBand().toList(),
    )

    private fun clearEdges() {
        sampledWithinSteps = false
        edgeSoc0 = Double.NaN
        edgeRemaining0 = Double.NaN
        edgeSoc = Double.NaN
        edgeRemaining = Double.NaN
    }

    /**
     * One battery reading [socPercent] while [remainingKwh] (model, central, without in-trip correction) is still to
     * drive. [socErrorPoints] is the reading's own uncertainty (0 for OBD2, a few points typed). [aheadByBand] splits
     * [remainingKwh] by kind of road (always the same order); null when the route is not known in detail.
     */
    @Synchronized
    fun observe(
        socPercent: Double,
        remainingKwh: Double,
        kwhPerPoint: Double,
        socErrorPoints: Double,
        aheadByBand: DoubleArray? = null,
    ): InTripEstimate? {
        if (!socPercent.isFinite() || !remainingKwh.isFinite() || !(kwhPerPoint > 0)) return null
        noteReading(socPercent, remainingKwh, kwhPerPoint, socErrorPoints, aheadByBand)
        val meterUsed = meterUsedKwh()
        val fromMeter = meterUsed != null
        val window = windowEvidence(meterUsed, socPercent, remainingKwh, kwhPerPoint)
        if (socPercent <= lowSoc) lowEvidence = window
        val (windowObserved, windowPredicted) = window
        val observed = closedObserved + windowObserved
        val predicted = closedPredicted + windowPredicted
        val evidence = Evidence.of(
            observed = observed,
            predicted = predicted.coerceAtLeast(0.0),
            gaugeKwh = if (fromMeter) 0.0 else gaugePoints(observed > predicted) * kwhPerPoint,
            readingKwh = if (fromMeter || denseSoc) 0.0 else readingPoints(socErrorPoints) * kwhPerPoint,
            decayKwh = GaugeBehaviour.DECAY_POINTS * kwhPerPoint,
        )
        val likeness = likeness(aheadByBand, frugal = evidence.bias < 0)
        val ofPace = if (evidence.bias < 0) 1 - jammedShare else 1.0
        val ratio = (1 + evidence.bias * likeness.transfer * ofPace).coerceIn(MIN_RATIO, MAX_RATIO)
        // The level is true when it was read changing, not later: between two changes (or for a typed level held for
        // kilometres) the car keeps using energy the level does not show yet. The arrival is counted from the last
        // change, with the energy that was still to drive then, so it neither drifts up nor wanders between readings.
        // The energy meter changes nothing to that: it says how much is used, not where the battery stands.
        val (anchorSoc, anchorRemaining) =
            if (edgeSoc.isFinite()) edgeSoc to edgeRemaining else startSoc to startRemainingKwh
        val left = anchorRemaining.coerceAtLeast(0.0)
        // The gauge catches up on the way: what it still hides (negative) is paid before the arrival.
        val catchUp = evidence.gaugeKwh * (1 - exp(-left / (GaugeBehaviour.DECAY_POINTS * kwhPerPoint)))
        val ahead = left * ratio
        val central = anchorSoc - (ahead - catchUp) / kwhPerPoint
        // What is left unknown of the bias once this much of it was seen, on roads this close to the ones ahead. Until
        // it is smaller, the prudent figure stays the one of the preparation: a few frugal slow kilometres say little
        // of a motorway, and what they seem to save is not counted on.
        val unknown = BIAS_SIGMA * sqrt(1 - if (measured) evidence.weight * likeness.known else 0.0)
        val share = unknown.coerceIn(minOf(MIN_SHARE, baseShare), baseShare + (1 - ratio).coerceAtLeast(0.0))
        val prudent = central - left * maxOf(ratio, 1.0) * share / kwhPerPoint - socErrorPoints
        val low = prudent < reservePercent
        return InTripEstimate(central, prudent, ratio, observed, predicted, fromMeter, low, remainingKwh, kwhPerPoint)
    }

    /**
     * Noise of a drop of the level. The doubt on a level followed by the model grows with the way driven, but it is
     * that of the level: the drop is the energy of the speeds really driven, and a pace held for long must tell.
     */
    private fun readingPoints(errorPoints: Double) =
        COARSE_READING_POINTS + if (measured) errorPoints else minOf(errorPoints, FOLLOWED_POINTS)

    private fun gaugePoints(usedMore: Boolean) = if (usedMore) gauge.leadPoints else gauge.lagPoints

    /**
     * A new window on the first reading, a new route or a charge; a switch to the meter once it answers. A new route
     * is announced ([routeChanged]) or seen: the energy left grew, or fell by far more than the battery lost since the
     * last reading (a closer destination). The old window is closed at the last reading on the old route.
     */
    private fun noteReading(
        socPercent: Double,
        remainingKwh: Double,
        kwhPerPoint: Double,
        socErrorPoints: Double,
        bands: DoubleArray?,
    ) {
        if (lastSoc.isFinite()) {
            val step = kotlin.math.abs(socPercent - lastSoc)
            if (step > 0.0 && step < FINE_STEP_POINTS) fineSteps = true
        }
        denseSoc = socErrorPoints <= 0.0 && fineSteps
        val opened = updateWindow(socPercent, remainingKwh, kwhPerPoint, measured = socErrorPoints <= 0.0)
        if (socPercent != lastSoc) chargeAnnounced = false
        if (opened) {
            drivenBands = drivenByBand()
            startBands = bands?.copyOf()
        }
        lastBands = bands?.copyOf()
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
    private fun updateWindow(
        socPercent: Double,
        remainingKwh: Double,
        kwhPerPoint: Double,
        measured: Boolean,
    ): Boolean {
        val newRoute = routeChangePending || otherRoute(socPercent, remainingKwh, kwhPerPoint)
        routeChangePending = false
        val charged = charged(socPercent, remainingKwh, kwhPerPoint)
        if (!startSoc.isFinite() || newRoute || charged) {
            if (charged) {
                val corrected = !measured && !chargeAnnounced && socPercent - lowSoc <= CORRECTION_POINTS
                if (!corrected) keep(lowEvidence)
            } else if (startSoc.isFinite()) {
                closeWindow(if (lastSoc.isFinite()) lastSoc else socPercent, kwhPerPoint)
            }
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

    /**
     * The level rose since its lowest of the window by more than the way down explains (downhill, the energy left
     * grows). Compared with the start of the window only, leaving at 100 % and charging to 90 % was no charge: the gain
     * passed for energy saved, and the arrival was announced 15 points too high.
     */
    private fun charged(socPercent: Double, remainingKwh: Double, kwhPerPoint: Double): Boolean {
        if (!lowSoc.isFinite() || socPercent <= lowSoc) {
            lowSoc = socPercent
            lowRemainingKwh = remainingKwh
            return false
        }
        val downhill = (remainingKwh - lowRemainingKwh).coerceAtLeast(0.0) / kwhPerPoint
        return socPercent > lowSoc + downhill + CHARGE_POINTS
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
        lowSoc = socPercent
        lowRemainingKwh = remainingKwh
        lowEvidence = 0.0 to 0.0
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
        return (now.netKwh - start) * levelFactor
    }

    /** Predicted energy driven so far by kind of road: closed windows, and the open one up to the last reading. */
    private fun drivenByBand(): DoubleArray {
        val start = startBands ?: return drivenBands
        val last = lastBands ?: return drivenBands
        return DoubleArray(start.size) {
            (drivenBands.getOrNull(it) ?: 0.0) + (start[it] - (last.getOrNull(it) ?: 0.0)).coerceAtLeast(0.0)
        }
    }

    /**
     * How much of the bias seen so far holds for the road ahead, 0..1: part of it is common to every road (heating,
     * battery, wind, load), part belongs to one kind of road. 1 on the same mix of roads or when unknown.
     *
     * @param transfer how much of the bias to expect ahead; @param known how much of the doubt ahead it lifts.
     */
    private class Likeness(val transfer: Double = 1.0, val known: Double = 1.0)

    private fun likeness(ahead: DoubleArray?, frugal: Boolean): Likeness {
        val left = ahead?.let(::shares) ?: return Likeness()
        val done = shares(drivenByBand()) ?: return Likeness()
        val roadShare = if (frugal) FRUGAL_ROAD_SHARE else ROAD_SHARE
        fun common(a: DoubleArray, b: DoubleArray) =
            1 - roadShare + roadShare * a.indices.sumOf { a[it] * (b.getOrNull(it) ?: 0.0) }
        val shared = common(left, done)
        val ofLeft = common(left, left)
        val ofDone = common(done, done)
        // What was saved in town must not pass for a saving on the motorway because some motorway was driven since.
        val transfer = (shared / if (frugal) maxOf(ofDone, ofLeft) else ofDone).coerceAtMost(1.0)
        return Likeness(transfer, (transfer * shared / ofLeft).coerceAtMost(1.0))
    }

    private fun shares(kwh: DoubleArray): DoubleArray? {
        val positive = DoubleArray(kwh.size) { kwh[it].coerceAtLeast(0.0) }
        val total = positive.sum()
        return if (total > 0) DoubleArray(kwh.size) { positive[it] / total } else null
    }

    /**
     * Observed minus predicted, shared between its causes in proportion to their variances (linear Gaussian model).
     *
     * @param bias lasting relative error of the prediction; [gaugeKwh] what the gauge misreads now (negative: it has
     * not shown all the energy used); [weight] how much of the bias is known, 0..1.
     */
    private class Evidence(val bias: Double, val gaugeKwh: Double, val weight: Double) {
        companion object {
            fun of(
                observed: Double,
                predicted: Double,
                gaugeKwh: Double,
                readingKwh: Double,
                decayKwh: Double,
            ): Evidence {
                val biasVar = BIAS_SIGMA * BIAS_SIGMA * predicted * predicted
                val lag = gaugeKwh * exp(-predicted / decayKwh)
                val gaugeVar = lag * lag
                val total =
                    biasVar + LOCAL_SIGMA_KWH * LOCAL_SIGMA_KWH * predicted + gaugeVar + readingKwh * readingKwh
                if (total <= 0) return Evidence(0.0, 0.0, 0.0)
                val gap = observed - predicted
                val weight = biasVar / total
                val bias = if (predicted > 0) weight * gap / predicted else 0.0
                return Evidence(bias, gaugeVar / total * gap, weight)
            }
        }
    }

    private fun closeWindow(socNow: Double, kwhPerPoint: Double) {
        keep(windowEvidence(meterUsedKwh(), socNow, lastRemainingKwh, kwhPerPoint))
    }

    private fun keep(evidence: Pair<Double, Double>) {
        val (observed, predicted) = evidence
        if (predicted > MIN_PREDICTED_KWH) {
            closedPredicted += predicted
            closedObserved += observed
        }
    }

    companion object {
        /** Expected lasting error of the energy prediction on one trip (1 sigma, share of it). */
        const val BIAS_SIGMA = 0.20

        /** Part of that error that belongs to the kind of road, not to the car or the day. */
        const val ROAD_SHARE = 0.35

        /**
         * The same when the car used less than expected: hardly counted for another kind of road. A slow start taken
         * for a frugal car made the arrival over a motorway climb by 4 points, then come back.
         */
        const val FRUGAL_ROAD_SHARE = 0.8

        /**
         * Local error of the prediction (junctions, speed at the reading, a climb cut in 1 km pieces): 1 sigma.
         * Measured with voltage × current on the five trips of the corpus, each trip's own bias removed: 0.14 to 0.17
         * for stretches of 0.3 to 1.2 kWh.
         */
        const val LOCAL_SIGMA_KWH = 0.16

        /** Whole or half points: noise of a drop read on them, on top of the reading's own error. */
        const val COARSE_READING_POINTS = 0.5

        /** The most a followed level adds to it: the reading of the typed level it comes from. */
        const val FOLLOWED_POINTS = 2.0

        /** A level that moved by less than this between two readings is read finer than half points. */
        const val FINE_STEP_POINTS = 0.25

        /**
         * The meter is used only when its sampling uncertainty is under 10 % of what it counted (plus a small floor
         * at the start): at the 20 s period of the Alpha 4 e-208 profile it was about 15 %.
         */
        const val MAX_METER_SIGMA_SHARE = 0.10
        const val METER_SIGMA_FLOOR_KWH = 0.05
        const val MIN_PREDICTED_KWH = 0.2

        /** The heat left falls while driving, a little up and down with the road; a rise like this is a cold cabin. */
        const val REHEATED_KWH = 0.1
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

        /** A typed level this much above the one before it, or less, may only put it right. */
        const val CORRECTION_POINTS = 15.0
    }
}
