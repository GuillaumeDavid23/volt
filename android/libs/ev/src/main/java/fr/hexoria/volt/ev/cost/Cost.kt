package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced

/**
 * An amount in euros, or the reason it is unknown. An unknown amount is never treated as zero: totals that need
 * it are unknown too ([plus]), and the UI says which part is missing.
 */
sealed interface Money {
    /** [provenance] is the weakest provenance among the parts that made the amount. */
    data class Known(val eur: Double, val provenance: Provenance) : Money

    data class Unknown(val missing: Set<String>) : Money

    operator fun plus(other: Money): Money = when {
        this is Known && other is Known -> Known(eur + other.eur, weakest(provenance, other.provenance))
        else -> Unknown(missingOf(this) + missingOf(other))
    }

    companion object {
        val ZERO: Money = Known(0.0, Provenance.MEASURED)

        @JvmStatic
        fun unknown(what: String): Money = Unknown(setOf(what))

        @JvmStatic
        fun of(eur: Double, provenance: Provenance): Money = Known(eur, provenance)

        private fun missingOf(m: Money): Set<String> = (m as? Unknown)?.missing.orEmpty()

        /** Order of trust, most to least: a total is only as good as its weakest part. */
        private val TRUST = listOf(
            Provenance.MEASURED,
            Provenance.PROVIDER,
            Provenance.MANUFACTURER,
            Provenance.MANUAL,
            Provenance.ESTIMATED,
            Provenance.SIMULATED,
            Provenance.UNKNOWN,
        )

        internal fun weakest(a: Provenance, b: Provenance): Provenance =
            if (TRUST.indexOf(a) >= TRUST.indexOf(b)) a else b
    }
}

/**
 * Energy prices of one vehicle. Only the fields its powertrain uses are shown to the driver. Prefilled values must
 * carry [Provenance.ESTIMATED] and a [Sourced.source]; a field left null is unknown, never free.
 *
 * @param offPeakShare share of home charging done at the off-peak price, 0..1, when both home prices are set.
 */
data class EnergyTariffs(
    val homeEurPerKwh: Sourced<Double>? = null,
    val homeOffPeakEurPerKwh: Sourced<Double>? = null,
    val offPeakShare: Double = 0.0,
    val publicAcEurPerKwh: Sourced<Double>? = null,
    val publicDcEurPerKwh: Sourced<Double>? = null,
    val fuelEurPerLiter: Sourced<Double>? = null,
) {
    init {
        require(offPeakShare in 0.0..1.0) { "offPeakShare out of 0..1: $offPeakShare" }
    }

    /** Price of a kWh charged at home, blending peak and off-peak when both are known. */
    fun homeKwhPrice(): Money {
        val peak = homeEurPerKwh ?: return Money.unknown(HOME_PRICE)
        val offPeak = homeOffPeakEurPerKwh
        if (offPeak == null || offPeakShare == 0.0) return Money.of(peak.value, peak.provenance)
        val blended = peak.value * (1 - offPeakShare) + offPeak.value * offPeakShare
        return Money.of(blended, Money.weakest(peak.provenance, offPeak.provenance))
    }

    fun fuelLiterPrice(): Money =
        fuelEurPerLiter?.let { Money.of(it.value, it.provenance) } ?: Money.unknown(FUEL_PRICE)

    companion object {
        const val HOME_PRICE = "home electricity price"
        const val FUEL_PRICE = "fuel price"
        const val AC_PRICE = "public AC price"
        const val DC_PRICE = "public DC price"
        const val STATION_PRICE = "station price"
        const val TOLL_PRICE = "toll price"
    }
}
