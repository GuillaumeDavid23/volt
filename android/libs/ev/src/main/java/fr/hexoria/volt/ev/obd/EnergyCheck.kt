package fr.hexoria.volt.ev.obd

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Automatic check, on one vehicle, that the remaining-energy signal ([Signal.AVAILABLE_ENERGY]) tracks the battery
 * level (Guillaume's decision of 17/12/2026: validation at 3 levels, vehicle by vehicle, nothing asked of the driver).
 *
 * Pairs of (level, energy) read within [PAIR_WINDOW_MS] are kept, one per [BUCKET_POINTS]-point band of level (the
 * latest wins). The signal is validated when, at once:
 *  - at least [MIN_LEVELS] bands spanning [MIN_SPREAD_POINTS] points are known;
 *  - a straight line energy = a × level + b fits every band within [maxResidualKwh];
 *  - the full-battery energy a × 100 lies within [MIN_FULL_SHARE]..[MAX_FULL_SHARE] of the vehicle's usable capacity
 *    and the energy at 0 % (b) within ±[MAX_ZERO_SHARE] of it.
 * A later pair that breaks the fit withdraws the validation at once: the energy leaves the calculations again.
 *
 * It says the signal behaves like the battery's energy on this car; it does not turn the PID into
 * [PidConfidence.VEHICLE_VALIDATED] for every car. Bound to the profile [fingerprint] and the [adapter], as
 * [ObdApproval].
 */
data class EnergyCheck(
    val fingerprint: String,
    val adapter: String,
    /** Band (level rounded to [BUCKET_POINTS]) → (level, energy in kWh). */
    val samples: Map<Int, Pair<Double, Double>> = emptyMap(),
) {
    /** Whether this check belongs to [profile] read through [adapterAddress]. */
    fun covers(profile: ObdVehicleProfile, adapterAddress: String?): Boolean =
        fingerprint == profile.fingerprint && adapterAddress != null && adapter.equals(adapterAddress, true)

    /** Adds one pair read on the car; the latest pair of a band replaces the older one. */
    fun with(socPercent: Double, energyKwh: Double): EnergyCheck {
        if (socPercent !in 0.0..PERCENT || !energyKwh.isFinite() || energyKwh < 0) return this
        val band = (socPercent / BUCKET_POINTS).roundToInt() * BUCKET_POINTS
        return copy(samples = samples + (band to (socPercent to energyKwh)))
    }

    /** Levels already checked, for the driver: "38, 55 and 80 %". */
    val levels: List<Int> get() = samples.values.map { it.first.roundToInt() }.sorted()

    val spreadPoints: Double
        get() = (samples.values.maxOfOrNull { it.first } ?: 0.0) - (samples.values.minOfOrNull { it.first } ?: 0.0)

    /**
     * Result for a vehicle of [usableCapacityKwh] (new battery). [throughputFullKwh]: energy of 100 points of level
     * measured on this car by pack voltage × current over real level drops, null while not measured. A straight,
     * plausible line is not enough: on the e-208 of the field tests (19/12/2026) the signal rose 3.9 kWh while
     * voltage × current measured 4.66 kWh over the same 10.2 points (45.8 kWh per 100 points), so the signal is not
     * the usable energy. It is validated only when it agrees with that measurement within [MAX_THROUGHPUT_GAP].
     */
    @JvmOverloads
    fun evaluate(usableCapacityKwh: Double, throughputFullKwh: Double? = null): Result {
        if (samples.size < MIN_LEVELS || spreadPoints < MIN_SPREAD_POINTS) return Result.COLLECTING
        val f = fit() ?: return Result.COLLECTING
        val full = f.pointsToFullKwh ?: return Result.COLLECTING
        val fits = f.maxResidualKwh <= maxResidualKwh(usableCapacityKwh)
        val plausible = full in usableCapacityKwh * MIN_FULL_SHARE..usableCapacityKwh * MAX_FULL_SHARE &&
            abs(f.interceptKwh ?: return Result.COLLECTING) <= usableCapacityKwh * MAX_ZERO_SHARE
        if (!fits || !plausible) return Result.INCONSISTENT
        val measured = throughputFullKwh?.takeIf { it.isFinite() && it > 0 } ?: return Result.COLLECTING
        return if (abs(full - measured) <= measured * MAX_THROUGHPUT_GAP) Result.VALIDATED else Result.INCONSISTENT
    }

    /**
     * Least-squares line energy = slope × level + intercept through the kept pairs, with what it implies, or null with
     * fewer than two distinct levels. With one pair only [ratioFullKwh] is known. Shown in the lab before [evaluate]
     * concludes: an interpretation is only a reading of the numbers, never a validation.
     */
    fun fit(): EnergyFit? {
        val points = samples.values.toList()
        if (points.isEmpty()) return null
        val ratio = points.map { it.second / it.first * PERCENT }.filter { it.isFinite() }.average()
            .takeIf { it.isFinite() }
        val n = points.size.toDouble()
        val meanX = points.sumOf { it.first } / n
        val meanY = points.sumOf { it.second } / n
        val sxx = points.sumOf { (it.first - meanX) * (it.first - meanX) }
        if (points.size < 2 || sxx <= 0.0) {
            return EnergyFit(points.size, spreadPoints, null, null, ratio, 0.0)
        }
        val slope = points.sumOf { (it.first - meanX) * (it.second - meanY) } / sxx
        val intercept = meanY - slope * meanX
        val residual = points.maxOf { abs(slope * it.first + intercept - it.second) }
        return EnergyFit(points.size, spreadPoints, slope, intercept, ratio, residual)
    }

    /**
     * Numbers behind the check. [slopeKwhPerPoint] and [interceptKwh] are null with fewer than two levels.
     *
     * @param ratioFullKwh mean of energy ÷ level × 100 over the pairs: the full-battery energy if the signal were
     * proportional to the level (one pair: 13.52 kWh at 37.57 % → 35.99 kWh).
     */
    data class EnergyFit(
        val pairs: Int,
        val spreadPoints: Double,
        val slopeKwhPerPoint: Double?,
        val interceptKwh: Double?,
        val ratioFullKwh: Double?,
        val maxResidualKwh: Double,
    ) {
        /** Energy of 100 points of level (slope × 100): the capacity basis the signal counts in. */
        val pointsToFullKwh: Double? get() = slopeKwhPerPoint?.let { it * PERCENT }

        /** Energy at 100 % on the fitted line (slope × 100 + intercept). */
        val impliedFullKwh: Double? get() = slopeKwhPerPoint?.let { it * PERCENT + (interceptKwh ?: 0.0) }

        /**
         * Level at which the fitted energy reaches zero: above 0 % means a bottom reserve the signal leaves out,
         * below 0 % an energy left at a displayed 0 %. Null without a line.
         */
        val zeroEnergySocPercent: Double?
            get() {
                val a = slopeKwhPerPoint ?: return null
                val b = interceptKwh ?: return null
                return if (a > 0) -b / a else null
            }

        /** Reading of the numbers, never a validation (see [EnergyCheck.evaluate]). */
        fun interpretation(usableCapacityKwh: Double): Interpretation {
            val zero = zeroEnergySocPercent ?: return Interpretation.SINGLE_LEVEL
            val b = interceptKwh ?: return Interpretation.SINGLE_LEVEL
            if (spreadPoints < MIN_SPREAD_POINTS || pairs < MIN_LEVELS) return Interpretation.TOO_CLOSE
            return when {
                abs(b) <= maxResidualKwh(usableCapacityKwh) -> Interpretation.PROPORTIONAL
                zero > 0 -> Interpretation.BOTTOM_RESERVE_EXCLUDED
                else -> Interpretation.ENERGY_BELOW_ZERO_DISPLAYED
            }
        }
    }

    enum class Interpretation {
        /** One level only: only the proportional ratio is known. */
        SINGLE_LEVEL,

        /** A line exists but the levels are too few or too close to read anything into it. */
        TOO_CLOSE,

        /** Energy proportional to the level: full energy = slope × 100 (capacity basis to compare with SoH). */
        PROPORTIONAL,

        /** Energy reaches zero above a displayed 0 %: the signal leaves a bottom reserve out. */
        BOTTOM_RESERVE_EXCLUDED,

        /** Energy still positive at a displayed 0 %: the signal includes a reserve below the displayed scale. */
        ENERGY_BELOW_ZERO_DISPLAYED,
    }

    enum class Result {
        /** Fewer than [MIN_LEVELS] levels, or too close together: the energy stays out of the calculations. */
        COLLECTING,

        /** The energy tracks the level on this car: it may replace level × capacity. */
        VALIDATED,

        /** Enough levels, but the energy does not track the level: decoding or unit to review, kept out. */
        INCONSISTENT,
    }

    fun encode(): String = listOf(
        VERSION,
        fingerprint,
        adapter,
        samples.entries.sortedBy { it.key }.joinToString(",") { "${it.value.first}:${it.value.second}" },
    ).joinToString("|")

    companion object {
        private const val VERSION = "e1"
        private const val FIELDS = 4
        private const val PERCENT = 100.0

        const val MIN_LEVELS = 3
        const val MIN_SPREAD_POINTS = 20.0
        const val BUCKET_POINTS = 5

        /** Energy and level must come from the same moment: the level is read every 10 s. */
        const val PAIR_WINDOW_MS = 20_000L

        const val MIN_FULL_SHARE = 0.5
        const val MAX_FULL_SHARE = 1.05
        const val MAX_ZERO_SHARE = 0.15

        /** Largest gap between the signal's full-battery energy and the voltage × current measurement. */
        const val MAX_THROUGHPUT_GAP = 0.08

        /** About one and a half points of level: the reading of the level and of the energy are 1 point apart. */
        private const val RESIDUAL_SHARE = 0.015
        private const val MIN_RESIDUAL_KWH = 0.5

        fun maxResidualKwh(usableCapacityKwh: Double): Double =
            maxOf(MIN_RESIDUAL_KWH, usableCapacityKwh * RESIDUAL_SHARE)

        @JvmStatic
        fun start(profile: ObdVehicleProfile, adapterAddress: String) = EnergyCheck(profile.fingerprint, adapterAddress)

        /** Null for anything unreadable or written by another format version: the check starts over then. */
        @JvmStatic
        fun decode(text: String?): EnergyCheck? {
            val f = text?.split("|") ?: return null
            if (f.size != FIELDS || f[0] != VERSION) return null
            var check = EnergyCheck(f[1], f[2])
            if (f[3].isNotEmpty()) {
                for (pair in f[3].split(",")) {
                    val p = pair.split(":")
                    val soc = p.getOrNull(0)?.toDoubleOrNull() ?: return null
                    val kwh = p.getOrNull(1)?.toDoubleOrNull() ?: return null
                    check = check.with(soc, kwh)
                }
            }
            return check
        }
    }
}
