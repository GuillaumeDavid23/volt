package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.time.LocalDate
import java.time.ZoneId

/**
 * Reads `toll_tariffs.json`, built by tools/volt/tolls from the grids the operators publish (docs/volt/TOLLS.md gives
 * the layout). A file that cannot be read gives no grid: tolls then stay « prix inconnu », never free.
 */
object TollTariffFile {
    const val FILE_NAME = "toll_tariffs.json"

    /** The only layout this app reads; the first one (APRR and AREA by station name) is gone. */
    const val VERSION = 2

    fun parse(json: String): TollGrid? = runCatching { grid(MiniJson.parseDoubles(json) as Map<*, *>) }.getOrNull()

    private fun grid(root: Map<*, *>): TollGrid {
        require(int(root["version"]) == VERSION) { "layout ${root["version"]}" }
        val kinds = TollStation.Kind.entries
        val stations = list(root["stations"]).map {
            val (name, road, kind) = list(it)
            TollStation(name as String, road as String, kinds[int(kind)])
        }
        val gates = list(root["gates"]).map(::int).chunked(GATE_FIELDS) {
            TollGrid.Gate(it[0] / DEGREES, it[1] / DEGREES, station = it[2], toleranceM = it.last().toDouble())
        }
        return TollGrid(
            stations,
            gates,
            list(root["tables"]).map { table(it as Map<*, *>) },
            list(root["timed"]).map {
                it as Map<*, *>
                TollGrid.Timed(int(it["station"]), hours(it), cents(list(it["prices"])))
            },
            list(root["varies"]).map {
                it as Map<*, *>
                TollGrid.Varying(list(it["stations"]).map(::int).toSet(), hours(it))
            },
        )
    }

    private fun table(m: Map<*, *>): TollGrid.Table {
        val from = m["validFrom"] as String
        val (year, month, day) = from.split('-')
        return TollGrid.Table(
            source = "${m["source"]} ($day/$month/$year)",
            validFromMs = LocalDate.parse(from).atStartOfDay(PARIS).toInstant().toEpochMilli(),
            closed = list(m["closed"]).chunked(CLOSED_FIELDS)
                .associate { TollGrid.key(int(it[0]), int(it[1])) to cents(it.drop(2)) },
            open = list(m["open"]).chunked(OPEN_FIELDS).associate { int(it[0]) to cents(it.drop(1)) },
        )
    }

    private fun hours(m: Map<*, *>) = TollGrid.Hours(
        days = (m["days"] as String?)?.let { TollGrid.Hours.Days.valueOf(it.uppercase()) },
        minutes = (m["hours"] as List<*>?)?.map { list(it).let { (a, b) -> int(a) until int(b) } },
        dates = (m["dates"] as List<*>?)?.let { (a, b) -> (a as String)..(b as String) },
    )

    private fun cents(prices: List<*>): IntArray {
        require(prices.size == TollClass.entries.size) { "${prices.size} prices" }
        return IntArray(prices.size) { int(prices[it]) }
    }

    private fun list(v: Any?) = v as List<*>

    private fun int(v: Any?) = (v as Number).toInt()

    private val PARIS = ZoneId.of("Europe/Paris")
    private const val DEGREES = 1e5
    private const val GATE_FIELDS = 4
    private const val CLOSED_FIELDS = 7
    private const val OPEN_FIELDS = 6
}
