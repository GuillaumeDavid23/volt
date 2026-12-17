package fr.hexoria.volt.ev.range

import kotlin.math.abs

/**
 * One learning window: real energy over the model's raw prediction (before any learned correction), with what the
 * driving looked like. Kept with the garage vehicle so the correction can be recomputed robustly.
 *
 * @param speedKmh average driving speed of the window (distance over time while moving), NaN when unknown.
 * @param tempC outside temperature during the window, null when unknown.
 */
data class CalibrationSample(
    val ratio: Double,
    val km: Double,
    val speedKmh: Double = Double.NaN,
    val tempC: Double? = null,
    val wet: Boolean = false,
    val measured: Boolean = false,
)

/** Speed bands, which stand for the road type (the route carries no road class). */
enum class SpeedBand(val maxKmh: Double) {
    URBAN(45.0),
    ROAD(75.0),
    EXPRESS(100.0),
    MOTORWAY(Double.MAX_VALUE),
    ;

    companion object {
        @JvmStatic
        fun of(speedKmh: Double): SpeedBand? = if (speedKmh.isFinite()) entries.first { speedKmh < it.maxKmh } else null
    }
}

/** Outside temperature bands. */
enum class TempBand(val maxC: Double) {
    FROST(2.0),
    COLD(10.0),
    MILD(20.0),
    WARM(Double.MAX_VALUE),
    ;

    companion object {
        @JvmStatic
        fun of(tempC: Double?): TempBand? = tempC?.takeIf { it.isFinite() }?.let { t -> entries.first { t < it.maxC } }
    }
}

/**
 * Robust correction of the physics model from learning windows (docs/volt/ENERGY_MODEL.md §6):
 *  - outliers out: a window further than [OUTLIER_MADS] median absolute deviations from the median is ignored once
 *    [MIN_FOR_OUTLIERS] windows exist;
 *  - km-weighted median, not a mean, so one odd trip cannot pull it;
 *  - shrinkage towards the physics model (1.0): the factor moves by km / (km + [GLOBAL_PRIOR_KM]) of the median's gap,
 *    so 20 km teach little and 300 km a lot;
 *  - bands (speed, temperature, rain) adjust the global factor the same way with their own, stronger prior
 *    ([BAND_PRIOR_KM]), and only with [MIN_BAND_KM] of driving in the band.
 */
object EnergyCalibration {
    const val GLOBAL_PRIOR_KM = 100.0
    const val BAND_PRIOR_KM = 80.0
    const val MIN_BAND_KM = 30.0
    const val OUTLIER_MADS = 3.0
    const val MIN_MAD = 0.05
    const val MIN_FOR_OUTLIERS = 4

    @JvmStatic
    fun inliers(samples: List<CalibrationSample>): List<CalibrationSample> {
        if (samples.size < MIN_FOR_OUTLIERS) return samples
        val median = weightedMedian(samples.map { it.ratio to 1.0 })
        val mad = maxOf(MIN_MAD, weightedMedian(samples.map { abs(it.ratio - median) to 1.0 }))
        return samples.filter { abs(it.ratio - median) <= OUTLIER_MADS * mad }
    }

    /** Global factor from [samples] (already [inliers]), 1.0 without any. */
    @JvmStatic
    fun globalFactor(samples: List<CalibrationSample>): Double = shrunk(samples, GLOBAL_PRIOR_KM)

    /**
     * Factor for driving at [speedKmh], [tempC], in the rain or not: the global factor times the band adjustments,
     * each relative to the global factor and shrunk towards 1.
     */
    @JvmStatic
    fun factor(
        samples: List<CalibrationSample>,
        global: Double,
        speedKmh: Double,
        tempC: Double?,
        wet: Boolean,
    ): Double {
        if (samples.isEmpty() || global <= 0) return global
        val relative = samples.map { it.copy(ratio = it.ratio / global) }
        val speed = SpeedBand.of(speedKmh)?.let { band ->
            adjust(relative.filter { SpeedBand.of(it.speedKmh) == band })
        }
        val temp = TempBand.of(tempC)?.let { band -> adjust(relative.filter { TempBand.of(it.tempC) == band }) }
        val rain = adjust(relative.filter { it.wet == wet && it.tempC != null })
        return global * (speed ?: 1.0) * (temp ?: 1.0) * (rain ?: 1.0)
    }

    private fun adjust(band: List<CalibrationSample>): Double? {
        if (band.sumOf { it.km } < MIN_BAND_KM) return null
        return shrunk(band, BAND_PRIOR_KM)
    }

    private fun shrunk(samples: List<CalibrationSample>, priorKm: Double): Double {
        val km = samples.sumOf { it.km }
        if (km <= 0) return 1.0
        val median = weightedMedian(samples.map { it.ratio to it.km })
        return 1 + (median - 1) * km / (km + priorKm)
    }

    /** Median of values weighted by their second member. */
    @JvmStatic
    fun weightedMedian(values: List<Pair<Double, Double>>): Double {
        val sorted = values.filter { it.second > 0 }.sortedBy { it.first }
        if (sorted.isEmpty()) return 1.0
        val half = sorted.sumOf { it.second } / 2
        var acc = 0.0
        for ((v, w) in sorted) {
            acc += w
            if (acc >= half) return v
        }
        return sorted.last().first
    }
}
