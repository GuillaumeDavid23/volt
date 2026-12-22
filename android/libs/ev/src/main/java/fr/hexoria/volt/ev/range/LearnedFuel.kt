package fr.hexoria.volt.ev.range

/**
 * One stretch whose fuel is really known: litres read on the car, or filled at the pump from full to full.
 * [modelLiters] is what the model gave for the same driving without anything learned.
 */
data class FuelSample(val km: Double, val realLiters: Double, val modelLiters: Double) {
    val ratio: Double get() = realLiters / modelLiters
}

/**
 * What VoltNav learned of a vehicle's real fuel consumption, kept with that vehicle and never shared with another.
 * Only confirmed litres enter it: a level VoltNav estimated itself would teach it nothing but its own error.
 */
data class LearnedFuel(val samples: List<FuelSample> = emptyList()) {
    val km: Double get() = samples.sumOf { it.km }

    /** 1.0 until [MIN_KM]; then the median of the samples by distance, pulled to 1 by [PRIOR_KM] of doubt. */
    val effectiveFactor: Double
        get() {
            if (km < MIN_KM) return 1.0
            val sorted = samples.sortedBy { it.ratio }
            var seen = 0.0
            val median = sorted.first {
                seen += it.km
                seen >= km / 2
            }.ratio
            return 1 + (median - 1) * km / (km + PRIOR_KM)
        }

    /** [sample] added when it is long enough and plausible, else unchanged. */
    fun plus(sample: FuelSample): LearnedFuel {
        val usable = sample.km >= MIN_SAMPLE_KM && sample.modelLiters > 0 && sample.ratio in MIN_RATIO..MAX_RATIO
        return if (usable) LearnedFuel((samples + sample).takeLast(MAX_SAMPLES)) else this
    }

    companion object {
        const val MIN_KM = 100.0
        const val PRIOR_KM = 200.0
        const val MIN_SAMPLE_KM = 20.0
        const val MAX_SAMPLES = 40

        /** Outside this a level was mistyped, or the tank was filled in between. */
        const val MIN_RATIO = 0.6
        const val MAX_RATIO = 1.7
    }
}
