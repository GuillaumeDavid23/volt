package fr.hexoria.volt.ev.cost

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One route of the planned result (the active one or an alternative the map shows), as the engine summarises it.
 *
 * @param motorwayKm length on motorways, null when unknown.
 */
data class RouteVariant(val active: Boolean, val facts: RouteFacts, val motorwayKm: Double? = null) {
    companion object {
        private const val STRIDE = 5
        private const val M_PER_KM = 1000.0

        /** Reads the flat [active, distM, timeS, tollM, motorwayM] array of the JNI; invalid entries are skipped. */
        @JvmStatic
        fun fromFlat(values: DoubleArray?): List<RouteVariant> {
            if (values == null) return emptyList()
            return (0 until values.size / STRIDE).mapNotNull {
                val o = it * STRIDE
                val (dist, time, toll) = Triple(values[o + 1], values[o + 2], values[o + 3])
                if (!(dist > 0 && time > 0)) return@mapNotNull null
                RouteVariant(values[o] == 1.0, RouteFacts(dist / M_PER_KM, time, km(toll)), km(values[o + 4]))
            }
        }

        private fun km(meters: Double): Double? = meters.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)
    }
}

/**
 * The shown route against the other one, said in one line (A3-7): only differences the driver can feel are put
 * forward ([TradeOff.MEANINGFUL_MINUTES], [TradeOff.MEANINGFUL_EUR]); an unknown energy price compares nothing.
 *
 * @param minutesFaster positive when the shown route is faster.
 * @param energyEurMore positive when the shown route uses more energy money; null when a price is unknown.
 */
data class VariantComparison(val minutesFaster: Int, val energyEurMore: Double?, val toll: TollChange) {
    enum class TollChange { SAME, ADDS_TOLL, AVOIDS_TOLL, UNKNOWN }

    val timeMatters: Boolean get() = abs(minutesFaster) >= TradeOff.MEANINGFUL_MINUTES
    val costMatters: Boolean get() = energyEurMore != null && abs(energyEurMore) >= TradeOff.MEANINGFUL_EUR
    val tollMatters: Boolean get() = toll == TollChange.ADDS_TOLL || toll == TollChange.AVOIDS_TOLL

    /** Nothing worth a sentence: the routes are equivalent for the driver. */
    val equivalent: Boolean get() = !timeMatters && !costMatters && !tollMatters

    companion object {
        /** Below this, a tolled length is a map artefact, as in [RouteCostQuote.toll]. */
        private const val MIN_TOLLED_KM = 0.2

        /**
         * Compares the active variant with the fastest other one; null with a single route. [energy] prices one
         * route's energy (same model and tariffs for both, so the difference is fair).
         */
        @JvmStatic
        fun of(variants: List<RouteVariant>, energy: (RouteFacts) -> Money): VariantComparison? {
            val active = variants.firstOrNull { it.active }?.facts ?: return null
            val other = variants.filter { !it.active }.minByOrNull { it.facts.totalTimeS }?.facts ?: return null
            val minutes = ((other.totalTimeS - active.totalTimeS) / SECONDS_PER_MIN).roundToInt()
            val a = energy(active)
            val b = energy(other)
            val more = if (a is Money.Known &&
                b is Money.Known
            ) {
                ((a.eur - b.eur) * CENTS).roundToInt() / CENTS
            } else {
                null
            }
            return VariantComparison(minutes, more, tollChange(active.tolledKm, other.tolledKm))
        }

        private fun tollChange(active: Double?, other: Double?): TollChange {
            if (active == null || other == null) return TollChange.UNKNOWN
            val a = active > MIN_TOLLED_KM
            val b = other > MIN_TOLLED_KM
            return when {
                a == b -> TollChange.SAME
                a -> TollChange.ADDS_TOLL
                else -> TollChange.AVOIDS_TOLL
            }
        }

        private const val SECONDS_PER_MIN = 60.0
        private const val CENTS = 100.0
    }
}
