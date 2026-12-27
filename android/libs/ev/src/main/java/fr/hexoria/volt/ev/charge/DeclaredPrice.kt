package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.cost.StationTariff
import fr.hexoria.volt.ev.garage.Provenance

/**
 * The `tarification` text of the IRVE file, read only where it gives one price per kWh and leaves no doubt:
 * « 0,54 € TTC / kWh », « HPC 49cts/Kwh », « par défaut : 0.4667€ par kwh de charge ». Undated and sometimes old, so
 * always indicative. Measured on 27/12/2026 against the published tariffs: 96 % agree (docs/volt/CHARGE_PRICES.md).
 */
object DeclaredPrice {
    /** Texts written by the operators' software, whose prices leave the VAT out without saying so. */
    private val SOFTWARE = Regex("(\\d+\\.\\d+)€ par kwh de charge")
    private val PER_KWH = Regex(
        "(\\d+(?:\\.\\d+)?)\\s*(€|euros?|eur|e|cts|cents?|ct)\\s*(?:ttc|ht)?\\s*(?:/|par|du|le)?\\s*(?:ttc|ht)?" +
            "\\s*(?:par |/)?\\s*kwh",
    )
    private val DECIMAL_COMMA = Regex("(\\d),(\\d)")
    private val WITHOUT_VAT = Regex("ht\\b")
    private val OTHER_FEES = Regex("min|heure|session|frais|départ|\\+")
    private const val VAT = 1.2
    private const val CENTS = 100.0

    /** Outside, the text means something else: a typing mistake, a price per session. */
    private val PLAUSIBLE = 0.10..1.20

    /** [StationTariff.partial] when the text speaks of other fees. */
    fun read(text: String?): StationTariff? {
        // The euro sign is often damaged in this file.
        val t = text?.lowercase()?.replace('\u0080', '€')?.replace(DECIMAL_COMMA, "$1.$2") ?: return null
        val price = (software(t) ?: written(t))?.takeIf { it in PLAUSIBLE } ?: return null
        return StationTariff(
            eurPerKwh = price,
            provenance = Provenance.ESTIMATED,
            reliable = true,
            partial = OTHER_FEES.containsMatchIn(t),
        )
    }

    private fun software(t: String): Double? = SOFTWARE.find(t)?.let { it.groupValues[1].toDouble() * VAT }

    private fun written(t: String): Double? {
        val forSubscribers = "abonn" in t && "non abonn" !in t && "non-abonn" !in t
        val withoutVat = WITHOUT_VAT.containsMatchIn(t)
        if (forSubscribers || (withoutVat && "ttc" in t)) return null
        val prices = PER_KWH.findAll(t).map { m ->
            m.groupValues[1].toDouble() / if (m.groupValues[2].startsWith("c")) CENTS else 1.0
        }.toSet()
        return prices.singleOrNull()?.let { if (withoutVat) it * VAT else it }
    }
}
