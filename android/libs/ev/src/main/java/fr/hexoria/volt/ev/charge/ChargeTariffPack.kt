package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.cost.StationTariff
import fr.hexoria.volt.ev.garage.Provenance
import java.io.BufferedReader

/**
 * Ad hoc charging tariffs by IRVE station id, from QualiCharge open data (tools/volt/charge_tariffs.py). Each row is
 * the tariff in force of the station's most powerful point, VAT included; the energy price can depend on the time
 * of day, so [tariff] takes the minute of the day the car charges there. A station absent from the pack has an
 * unknown price; [usual] then tells what its operator usually asks for, when it asks about the same everywhere.
 */
class ChargeTariffPack private constructor(
    private val rows: Map<String, Row>,
    private val usual: Map<String, List<Usual>>,
    val generated: String?,
) {
    /** Usual price of an operator for its stations up to [maxKw]. */
    private class Usual(val maxKw: Double, val eurPerKwh: Double)

    private class Band(val from: Int, val to: Int, val eurPerKwh: Double)

    private class Row(
        val flatEur: Double,
        val eurPerMinute: Double,
        val afterMin: Double,
        val bands: List<Band>,
        val partial: Boolean,
    )

    val size: Int get() = rows.size

    /** The tariff at [minuteOfDay] (0..1439), or at the cheapest band when the time is unknown. */
    fun tariff(stationId: String, minuteOfDay: Int? = null): StationTariff? {
        val row = rows[stationId] ?: return null
        val band = if (minuteOfDay == null) {
            row.bands.minByOrNull { it.eurPerKwh }
        } else {
            // OCPI: the first element whose restrictions match applies. Bands may run past midnight.
            row.bands.firstOrNull { minuteOfDay in it.from until it.to || minuteOfDay + DAY in it.from until it.to }
        } ?: return null
        return StationTariff(
            eurPerKwh = band.eurPerKwh,
            eurPerMinute = row.eurPerMinute.takeIf { it > 0 },
            perMinuteAfterMin = row.afterMin,
            sessionFeeEur = row.flatEur.takeIf { it > 0 },
            provenance = Provenance.PROVIDER,
            reliable = true,
            partial = row.partial,
        )
    }

    /**
     * What the operator of [stationId] usually asks for at [powerKw]: the median of its published tariffs, or its own
     * price page. Never the price of the station: indicative.
     */
    fun usual(stationId: String, powerKw: Double): StationTariff? =
        usual[stationId.take(OPERATOR)]?.firstOrNull { powerKw <= it.maxKw }?.let {
            StationTariff(eurPerKwh = it.eurPerKwh, provenance = Provenance.ESTIMATED, reliable = true)
        }

    companion object {
        /** Country and operator at the head of a station id, « FRPD1 ». */
        private const val OPERATOR = 5
        private const val USUAL = '='
        private const val USUAL_COLUMNS = 3
        private const val DAY = 24 * 60
        private const val COLUMNS = 5
        private const val PARTIAL = 5

        val EMPTY = ChargeTariffPack(emptyMap(), emptyMap(), null)

        fun parse(reader: BufferedReader): ChargeTariffPack {
            val rows = HashMap<String, Row>()
            val usual = HashMap<String, List<Usual>>()
            var generated: String? = null
            reader.forEachLine { line ->
                when {
                    line.startsWith("# Généré le ") -> generated = line.removePrefix("# Généré le ").trim()

                    line.startsWith("#") || line.isBlank() -> Unit

                    line[0] == USUAL -> parseUsual(line)?.let { (operator, price) ->
                        usual[operator] = (usual[operator].orEmpty() + price).sortedBy { it.maxKw }
                    }

                    else -> parseRow(line)?.let { (id, row) -> rows[id] = row }
                }
            }
            return ChargeTariffPack(rows, usual, generated)
        }

        /** « =FRPD1  1000  0.59 » : operator, up to this power, price. */
        private fun parseUsual(line: String): Pair<String, Usual>? {
            val f = line.drop(1).split('\t')
            if (f.size < USUAL_COLUMNS) return null
            return f[0] to Usual(f[1].toDoubleOrNull() ?: return null, f[2].toDoubleOrNull() ?: return null)
        }

        private fun parseRow(line: String): Pair<String, Row>? {
            val f = line.split('\t')
            if (f.size < COLUMNS) return null
            val bands = f[4].split(';').mapNotNull { band ->
                val (range, price) = band.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
                val (a, b) = range.split('-').takeIf { it.size == 2 } ?: return@mapNotNull null
                Band(
                    a.toIntOrNull() ?: return@mapNotNull null,
                    b.toIntOrNull() ?: return@mapNotNull null,
                    price.toDouble(),
                )
            }
            if (bands.isEmpty()) return null
            val row = Row(
                f[1].toDoubleOrNull() ?: 0.0,
                f[2].toDoubleOrNull() ?: 0.0,
                f[3].toDoubleOrNull() ?: 0.0,
                bands,
                f.getOrNull(PARTIAL) == "1",
            )
            return f[0] to row
        }
    }
}
