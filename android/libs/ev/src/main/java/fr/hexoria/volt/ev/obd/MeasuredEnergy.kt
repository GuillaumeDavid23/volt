package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import kotlin.math.abs

/**
 * Energy integrated from the pack voltage and current read on the car (P = U × I, trapezoids). These are DERIVED
 * values, computed by VoltNav from two measured signals: never a figure reported by the car's BMS.
 *
 * @param usedKwh energy that left the battery (driving, auxiliaries) over [coveredS].
 * @param regenKwh energy that went back into it (regeneration, charging) over [coveredS].
 * @param coveredS time covered by consecutive power samples at most [MeasuredEnergyIntegrator.maxGapMs] apart.
 * @param gapS time between samples further apart than that, or across a link loss: nothing is counted there.
 * @param sigmaKwh sampling uncertainty of the integral: each trapezoid may be off by up to half the power change times
 *   its duration (the power between two samples is not known), added in quadrature. About 0.4 kWh over a 26 min trip
 *   read every 20 s, a few hundredths every 2 s.
 */
data class EnergyMeter(
    val usedKwh: Double,
    val regenKwh: Double,
    val coveredS: Double,
    val gapS: Double,
    val sigmaKwh: Double = 0.0,
) {
    /** Net energy taken from the battery over [coveredS]. */
    val netKwh: Double get() = usedKwh - regenKwh

    /** Share of the elapsed time actually measured, 0..1; 0 when nothing elapsed. */
    val coverage: Double get() = if (coveredS + gapS > 0) coveredS / (coveredS + gapS) else 0.0

    companion object {
        @JvmField
        val ZERO = EnergyMeter(0.0, 0.0, 0.0, 0.0)
    }
}

/**
 * Which sign of the raw current means "the battery discharges". The e-CMP formula (D816, WiCAN Mokka-e) does not say,
 * and no export with the car driving or charging exists yet: [UNKNOWN] until one does (docs/volt/OBD2.md).
 */
enum class CurrentSign {
    /** A positive raw current is a discharge (driving). */
    DISCHARGE_POSITIVE,

    /** A negative raw current is a discharge. */
    DISCHARGE_NEGATIVE,

    /** Not established: used and regenerated energy cannot be told apart, only the two polarities. */
    UNKNOWN,
}

/** One instantaneous power, U × I, from a voltage and a current read at most [skewMs] apart. Raw sign of I. */
data class PowerSample(val atMs: Long, val powerW: Double, val voltageV: Double, val currentA: Double, val skewMs: Long)

/**
 * Energy by raw current polarity, which needs no sign convention: once the sign is known, one is "used" and the other
 * "regenerated" ([toMeter]).
 */
data class PolarityEnergy(
    val positiveKwh: Double,
    val negativeKwh: Double,
    val coveredS: Double,
    val gapS: Double,
    /** Charge through the pack over [coveredS], raw sign, in Ah (for [CurrentSignDetector]). */
    val chargeAh: Double,
    /** See [EnergyMeter.sigmaKwh]. */
    val sigmaKwh: Double = 0.0,
) {
    /** The meter under [sign], or null while it is [CurrentSign.UNKNOWN]: never guessed. */
    fun toMeter(sign: CurrentSign): EnergyMeter? = when (sign) {
        CurrentSign.DISCHARGE_POSITIVE -> EnergyMeter(positiveKwh, negativeKwh, coveredS, gapS, sigmaKwh)
        CurrentSign.DISCHARGE_NEGATIVE -> EnergyMeter(negativeKwh, positiveKwh, coveredS, gapS, sigmaKwh)
        CurrentSign.UNKNOWN -> null
    }
}

/**
 * Pairs voltage and current readings into [PowerSample]s and integrates them over time.
 *
 * - A power sample needs a voltage and a current read at most [maxSkewMs] apart (e-CMP reads D815 then D816 a few
 *   tens of ms apart every 2 s). Each reading makes at most one sample with the other signal's latest value.
 * - Two consecutive samples at most [maxGapMs] apart are joined by a trapezoid (split at the zero crossing when the
 *   polarity changes). Further apart, or across [interrupt] (link loss, stop, car asleep), the time is counted in
 *   [EnergyMeter.gapS] and no energy is extrapolated.
 * - Only [DataOrigin.MEASURED] readings count by default: simulated readings would make a simulated meter.
 *
 * Not thread-safe by itself: [ObdVehicleDataProvider] feeds it from its own thread, readers take [snapshot].
 */
class MeasuredEnergyIntegrator @JvmOverloads constructor(
    /** Explicit convention, e.g. once validated on a car. [CurrentSign.UNKNOWN] lets [detector] decide from data. */
    @Volatile var configuredSign: CurrentSign = CurrentSign.UNKNOWN,
    val maxSkewMs: Long = MAX_SKEW_MS,
    val maxGapMs: Long = MAX_GAP_MS,
    private val acceptedOrigin: DataOrigin = DataOrigin.MEASURED,
) {
    private var voltage: Pair<Long, Double>? = null
    private var current: Pair<Long, Double>? = null
    private var last: PowerSample? = null
    private var interrupted = false
    private var interruptedAtMs: Long? = null
    private var positiveWh = 0.0
    private var negativeWh = 0.0
    private var coveredMs = 0L
    private var gapMs = 0L
    private var varianceWh2 = 0.0
    private var chargeAs = 0.0

    /** Compares the integrated charge with the battery level to establish the sign; see [CurrentSignDetector]. */
    val detector = CurrentSignDetector()

    /** Receives every new power sample (the single place where they are produced). */
    @Volatile
    var onSample: ((PowerSample) -> Unit)? = null

    /** Number of power samples since [reset]. */
    @Volatile
    var samples: Int = 0
        private set

    /** The sign in force: the configured one, otherwise the one established from data, otherwise unknown. */
    val sign: CurrentSign
        get() = configuredSign.takeIf { it != CurrentSign.UNKNOWN } ?: detector.verdict

    /** Feeds any reading; only voltage, current and the battery level are used. Returns the new sample, if any. */
    @Synchronized
    fun onReading(reading: ObdReading): PowerSample? {
        if (reading.origin != acceptedOrigin) return null
        return when (reading.signal) {
            Signal.PACK_VOLTAGE -> {
                voltage = reading.timestampMs to reading.value
                pair(fresh = Signal.PACK_VOLTAGE)
            }

            Signal.PACK_CURRENT -> {
                current = reading.timestampMs to reading.value
                pair(fresh = Signal.PACK_CURRENT)
            }

            Signal.SOC_DISPLAY, Signal.SOC_BMS -> {
                detector.onSoc(reading.timestampMs, reading.value, snapshotLocked())
                null
            }

            else -> null
        }
    }

    /**
     * The link was lost, stopped or the car went to sleep at [atMs]: the next sample starts a new segment and the
     * time in between is a gap. Readings from before are dropped so they never pair with later ones.
     */
    @Synchronized
    fun interrupt(atMs: Long) {
        voltage = null
        current = null
        if (last != null && !interrupted) {
            interrupted = true
            interruptedAtMs = atMs
        }
    }

    /** Starts a new meter (a new trip). The configured sign stays. */
    @Synchronized
    fun reset() {
        voltage = null
        current = null
        last = null
        interrupted = false
        interruptedAtMs = null
        positiveWh = 0.0
        negativeWh = 0.0
        coveredMs = 0L
        gapMs = 0L
        varianceWh2 = 0.0
        chargeAs = 0.0
        samples = 0
        detector.reset()
    }

    /** Energy by polarity so far, independent of the sign. */
    @Synchronized
    fun snapshot(): PolarityEnergy = snapshotLocked()

    /** The meter under [sign], or null while the sign is unknown. */
    fun meter(): EnergyMeter? = snapshot().toMeter(sign)

    /** Last power sample, or null. Raw sign. */
    @Synchronized
    fun lastSample(): PowerSample? = last

    private fun snapshotLocked() = PolarityEnergy(
        positiveKwh = positiveWh / WH_PER_KWH,
        negativeKwh = negativeWh / WH_PER_KWH,
        coveredS = coveredMs / MS_PER_S,
        gapS = gapMs / MS_PER_S,
        chargeAh = chargeAs / S_PER_H,
        sigmaKwh = kotlin.math.sqrt(varianceWh2) / WH_PER_KWH,
    )

    private fun pair(fresh: Signal): PowerSample? {
        val v = voltage ?: return null
        val i = current ?: return null
        val skew = abs(v.first - i.first)
        if (skew > maxSkewMs) return null
        val at = maxOf(v.first, i.first)
        val previous = last
        if (previous != null && at <= previous.atMs) return null // same pair again, or out of order
        val sample = PowerSample(at, v.second * i.second, v.second, i.second, skew)
        // Each reading pairs once: the one that did not just arrive is consumed.
        if (fresh == Signal.PACK_VOLTAGE) current = null else voltage = null
        integrate(previous, sample)
        last = sample
        interrupted = false
        interruptedAtMs = null
        samples++
        onSample?.let { runCatching { it(sample) } }
        return sample
    }

    private fun integrate(a: PowerSample?, b: PowerSample) {
        if (a == null) return
        val dtMs = b.atMs - a.atMs
        if (interrupted || dtMs > maxGapMs) {
            gapMs += dtMs
            return
        }
        coveredMs += dtMs
        val dtS = dtMs / MS_PER_S
        chargeAs += (a.currentA + b.currentA) / 2 * dtS
        val p1 = a.powerW
        val p2 = b.powerW
        val bound = abs(p2 - p1) / 2 * dtS / S_PER_H
        varianceWh2 += bound * bound
        if (p1 >= 0 == p2 >= 0) {
            add((p1 + p2) / 2 * dtS / S_PER_H)
        } else {
            // Polarity changes inside the interval: split at the linear zero crossing.
            val t0 = dtS * abs(p1) / (abs(p1) + abs(p2))
            add(p1 / 2 * t0 / S_PER_H)
            add(p2 / 2 * (dtS - t0) / S_PER_H)
        }
    }

    private fun add(wh: Double) {
        if (wh >= 0) positiveWh += wh else negativeWh += -wh
    }

    companion object {
        /** Voltage and current further apart than this are not the same instant: no power. */
        const val MAX_SKEW_MS = 2_000L

        /**
         * Longest interval bridged by a trapezoid: the e-CMP voltage and current are read every 2 s since 4.5.3
         * ([ObdProfiles.POLL_ENERGY_MS]), the Kona's every 10 s; one missed Kona read is bridged, a longer hole is not.
         * The bridged intervals widen [EnergyMeter.sigmaKwh].
         */
        const val MAX_GAP_MS = 25_000L

        private const val WH_PER_KWH = 1000.0
        private const val MS_PER_S = 1000.0
        private const val S_PER_H = 3600.0
    }
}

/**
 * Establishes the current sign from the data of one trip: while the battery level falls by at least
 * [MIN_SOC_DROP_POINTS] (driving) the integrated raw charge must have one clear sign; a rise (charging) gives the
 * opposite. Nothing is decided on a parked car: its small current (+0.5 to +0.9 A on 17/12/2026, car on) is only a
 * hint.
 *
 * The verdict is a derived finding for this trip ([evidence] says why), shown in the energy lab. It is not written to
 * the profile: the sign becomes official only once a real export confirms it (docs/volt/OBD2.md).
 */
class CurrentSignDetector {
    private var firstSoc: Pair<Long, Double>? = null
    private var firstChargeAh = 0.0

    @Volatile
    var verdict: CurrentSign = CurrentSign.UNKNOWN
        private set

    /** Why the verdict was reached, or why not yet (for the lab and the export). */
    @Volatile
    var evidence: String = "no data"
        private set

    @Synchronized
    fun onSoc(atMs: Long, socPercent: Double, energy: PolarityEnergy) {
        val start = firstSoc
        if (start == null) {
            firstSoc = atMs to socPercent
            firstChargeAh = energy.chargeAh
            evidence = "waiting for a level change of $MIN_SOC_DROP_POINTS points"
            return
        }
        if (verdict != CurrentSign.UNKNOWN) return
        val dSoc = socPercent - start.second
        val dAh = energy.chargeAh - firstChargeAh
        if (abs(dSoc) < MIN_SOC_DROP_POINTS) return
        if (abs(dAh) < MIN_CHARGE_AH || energy.coveredS < MIN_COVERED_S) {
            evidence = "level moved ${fmt(dSoc)} points but only ${fmt(dAh)} Ah measured: inconclusive"
            return
        }
        // Level falls while the integral is positive: a positive raw current discharges.
        verdict = if ((dSoc < 0) == (dAh > 0)) CurrentSign.DISCHARGE_POSITIVE else CurrentSign.DISCHARGE_NEGATIVE
        evidence = "level ${fmt(dSoc)} points while ${fmt(dAh)} Ah (raw sign) flowed: $verdict"
    }

    @Synchronized
    fun reset() {
        firstSoc = null
        firstChargeAh = 0.0
        verdict = CurrentSign.UNKNOWN
        evidence = "no data"
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.ROOT, "%+.1f", v)

    companion object {
        /** Well above the 1-point jitter of the displayed level. */
        const val MIN_SOC_DROP_POINTS = 2.0

        /** 2 points of a 46 kWh pack at 390 V are about 2.4 Ah: a clear integral is half of that at least. */
        const val MIN_CHARGE_AH = 1.0

        /** At least 5 minutes of integrated current. */
        const val MIN_COVERED_S = 300.0
    }
}
