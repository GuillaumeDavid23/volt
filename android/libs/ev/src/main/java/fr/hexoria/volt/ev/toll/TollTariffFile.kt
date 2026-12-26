package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads `toll_tariffs.json` (built by tools/volt/toll_tariffs.py from the APRR and AREA files of data.gouv.fr,
 * Licence Ouverte 2.0). Station ids are the station names of the tariff grids. A file that cannot be read gives no
 * table: tolls then stay « prix inconnu », never free.
 */
object TollTariffFile {
    const val FILE_NAME = "toll_tariffs.json"

    fun parse(json: String): List<TollTariffTable> {
        val root = runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
        val source = root["source"] as? String ?: return emptyList()
        return (root["tables"] as? List<*>).orEmpty().mapNotNull {
            runCatching { table(it as Map<*, *>, source) }.getOrNull()
        }
    }

    private fun table(m: Map<*, *>, source: String): TollTariffTable {
        val network = m["network"] as String
        val validFrom = LocalDate.parse(m["validFrom"] as String).atStartOfDay(PARIS).toInstant().toEpochMilli()
        val stations = (m["stations"] as List<*>).map { it as String }
        val symmetric = m["symmetric"] == true
        val prices = HashMap<TollTariffTable.Key, Map<TollClass, Double>>()
        for (row in m["closed"] as List<*>) {
            val r = row as List<*>
            val a = stations[(r[0] as Number).toInt()]
            val b = stations[(r[1] as Number).toInt()]
            val byClass = classes(r, CLOSED_PRICES_AT)
            prices[TollTariffTable.Key(a, b)] = byClass
            if (symmetric) prices[TollTariffTable.Key(b, a)] = byClass
        }
        for (row in m["open"] as List<*>) {
            val r = row as List<*>
            prices[TollTariffTable.Key(stations[(r[0] as Number).toInt()], null)] = classes(r, OPEN_PRICES_AT)
        }
        val file = m["file"] as? String ?: network
        return TollTariffTable(network, validFromMs = validFrom, source = "$source, $file", prices = prices, stations)
    }

    private fun classes(r: List<*>, from: Int): Map<TollClass, Double> =
        TollClass.entries.mapIndexed { i, c -> c to (r[from + i] as Number).toDouble() }.toMap()

    /** Grid names and map names compared without case, accents or punctuation ("ST" and "SAINT" kept apart). */
    fun normalize(name: String): String = VehicleCatalog.normalize(name)

    private val PARIS = ZoneId.of("Europe/Paris")
    private const val CLOSED_PRICES_AT = 3
    private const val OPEN_PRICES_AT = 1
}
