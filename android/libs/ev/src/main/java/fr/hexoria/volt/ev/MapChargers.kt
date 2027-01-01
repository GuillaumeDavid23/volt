package fr.hexoria.volt.ev

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream

/**
 * Reads the pack of the OpenStreetMap chargers that the IRVE file does not know, built by
 * `tools/volt/osm_chargers_pack.py` (gzip TSV). Source: OpenStreetMap contributors, ODbL 1.0; the header lines carry
 * the attribution. Each one is [ChargerDoubt.OSM_ONLY]: drawn on the map « à confirmer », never planned.
 */
object OsmChargersPack {
    const val SOURCE = "OSM"
    private const val FIELDS = 7

    class Result(val header: List<String>, val stations: List<ChargingStation>)

    fun readGzip(input: InputStream): Result {
        val header = ArrayList<String>()
        val stations = ArrayList<ChargingStation>()
        BufferedReader(InputStreamReader(GZIPInputStream(input), Charsets.UTF_8)).useLines { lines ->
            for (line in lines) {
                when {
                    line.startsWith("#") -> header.add(line.removePrefix("#").trim())
                    line.isNotBlank() -> parse(line)?.let(stations::add)
                }
            }
        }
        return Result(header, stations)
    }

    internal fun parse(line: String): ChargingStation? {
        val f = line.split('\t')
        if (f.size < FIELDS) return null
        return ChargingStation(
            id = f[0],
            name = f[5],
            lat = f[1].toDoubleOrNull() ?: return null,
            lon = f[2].toDoubleOrNull() ?: return null,
            // 0 when OpenStreetMap does not say it.
            maxPowerKw = f[3].toDoubleOrNull() ?: 0.0,
            connectors = IrvePack.connectors(f[4]),
            network = f[6].ifBlank { null },
            source = SOURCE,
            doubts = setOf(ChargerDoubt.OSM_ONLY),
        )
    }
}

/**
 * Chargers reported as not there by testers, by id (IRVE id or OpenStreetMap n/w/r id), one per line, then a tab and
 * anything else (date, number of reports). They leave the map, the planner and « la plus proche »: the open data is not
 * changed, so a report that turns out wrong is undone by taking the line out. Lines starting with « # » are comments.
 */
object ChargerReports {
    fun parse(text: String): Set<String> = text.lineSequence()
        .map { it.substringBefore('\t').trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toSet()

    fun without(stations: List<ChargingStation>, reported: Set<String>): List<ChargingStation> =
        if (reported.isEmpty()) stations else stations.filterNot { it.id in reported }
}

/** Which chargers the map draws: those of the IRVE pack, then those of OpenStreetMap only. */
object MapChargers {
    /**
     * @param hideSlow the driver's choice of hiding the slow chargers ([isSlow]); a charger of unknown power is never
     * slow, so it stays.
     */
    fun shown(
        irve: List<ChargingStation>,
        osmOnly: List<ChargingStation>,
        reported: Set<String>,
        hideSlow: Boolean,
        isSlow: (ChargingStation) -> Boolean,
    ): List<ChargingStation> {
        val all = ChargerReports.without(irve, reported) + ChargerReports.without(osmOnly, reported)
        return if (hideSlow) all.filterNot { it.maxPowerKw > 0 && isSlow(it) } else all
    }
}
