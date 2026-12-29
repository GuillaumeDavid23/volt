package fr.hexoria.volt.ev

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.floor

/**
 * Reads the station pack built by `tools/volt/irve_pack.py` (gzip TSV, one station per line).
 * Source data: French IRVE consolidated file, Licence Ouverte 2.0; the header lines carry the attribution.
 */
object IrvePack {
    const val SOURCE = "IRVE"

    /** Luxembourg, from `tools/volt/chargy_pack.py` (data.public.lu, CC0); same columns, not compressed. */
    const val CHARGY = "Chargy"
    private const val FIELDS = 10

    /**
     * Header comment lines ("# ..."), kept for attribution and data date.
     * [brokenLines] counts station lines that could not be parsed: a sign of a damaged pack.
     */
    class Result(val header: List<String>, val stations: List<ChargingStation>, val brokenLines: Int = 0)

    fun readGzip(input: InputStream): Result = read(GZIPInputStream(input))

    /** Header lines only, without reading the stations: enough to compare two packs. */
    fun readHeaderGzip(input: InputStream): List<String> =
        BufferedReader(InputStreamReader(GZIPInputStream(input), Charsets.UTF_8)).useLines { lines ->
            lines.takeWhile { it.startsWith("#") }.map { it.removePrefix("#").trim() }.toList()
        }

    /** "Source last modified" date (yyyy-MM-dd) of a pack header, or null. */
    fun sourceDate(header: List<String>): String? = header.firstNotNullOfOrNull {
        it.substringAfter("Source last modified: ", "").substringBefore(";").trim().ifBlank { null }
    }

    fun read(input: InputStream, source: String = SOURCE): Result {
        val header = ArrayList<String>()
        val stations = ArrayList<ChargingStation>()
        var broken = 0
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
            for (line in lines) {
                when {
                    line.startsWith("#") -> header.add(line.removePrefix("#").trim())
                    line.isNotBlank() -> parse(line, source)?.let(stations::add) ?: broken++
                }
            }
        }
        return Result(header, ChargerNames.withSiteNames(stations.filterNot { hidden(it.name) }), broken)
    }

    /**
     * « [INVI] EES Saint Priest », « [PRIVEE] … »: their operator hides them from its own drivers, or tests them, but
     * declares them open to all. Same thing for « Réservé exclusivement aux taxis », « Parking salariés »: the file
     * says open to all, the name says who may enter. Never a place to send a car with little battery.
     */
    private fun hidden(name: String) =
        HIDDEN.containsMatchIn(name) || (RESERVED.containsMatchIn(name) && !CUSTOMERS.containsMatchIn(name))

    internal fun parse(line: String, source: String = SOURCE): ChargingStation? {
        val f = line.split('\t')
        if (f.size < FIELDS) return null
        val lat = f[1].toDoubleOrNull() ?: return null
        val lon = f[2].toDoubleOrNull() ?: return null
        val kw = f[3].toDoubleOrNull() ?: return null
        val connectors = connectors(f[4])
        return ChargingStation(
            id = f[0],
            name = f[7],
            lat = lat,
            lon = lon,
            maxPowerKw = kw,
            connectors = connectors,
            pointCount = f[5].toIntOrNull(),
            network = ChargerNames.network(f[6], f[7]),
            pricing = f[9].ifBlank { null },
            cardPayment = when (f[8]) {
                "1" -> true
                "0" -> false
                else -> null
            },
            source = source,
            // Optional eleventh column (packs built since Alpha 4 campaign 3).
            town = f.getOrNull(TOWN)?.trim()?.ifEmpty { null },
            // Optional twelfth column (packs built since 6.1). Nearly all are the same text: kept once.
            // Optional thirteenth column (packs built since 27/12/2026).
            fastPointCount = f.getOrNull(FAST)?.trim()?.toIntOrNull(),
            hours = f.getOrNull(HOURS)?.trim()?.ifEmpty { null }?.let { if (it == ALWAYS) ALWAYS else it },
            // Optional fourteenth column (packs built since 28/12/2026).
            doubts = f.getOrNull(DOUBTS)?.let(ChargerDoubt::of).orEmpty(),
        )
    }

    private val HIDDEN = Regex("^(\\[(INVI|PRIV|PRIVEE|TEST)]|\\(PRIV[EÉ]E?\\))", RegexOption.IGNORE_CASE)

    /** Only wordings seen in the national file; « Colis Privé », « La Flotte en Ré » or « Réserve » are places. */
    private val RESERVED = Regex(
        "R[EÉ]SERV[EÉ]E?S? (EXCLUSIVEMENT )?(AUX?|À) |BASE ARRI[EÈ]RE TAXI|PARKING FLOTTE|" +
            "SALARI[EÉ]S|COLLABORATEURS|EMPLOY[EÉ]E?S|\\bPERSONNEL\\b",
        RegexOption.IGNORE_CASE,
    )

    /** « Collaborateurs & clients », « réservé aux employés et à la clientèle »: a driver may charge there. */
    private val CUSTOMERS = Regex("CLIENT", RegexOption.IGNORE_CASE)

    /** C = CCS, T = Type 2, H = CHAdeMO; other letters are left out. */
    fun connectors(letters: String): Set<Connector> = letters.mapNotNull {
        when (it) {
            'C' -> Connector.CCS
            'T' -> Connector.TYPE2
            'H' -> Connector.CHADEMO
            else -> null
        }
    }.toSet()

    private const val TOWN = 10
    private const val HOURS = 11
    private const val FAST = 12
    private const val DOUBTS = 13
    private const val ALWAYS = "24/7"
}

/** Fixed-size lat/lon grid over a station list; good enough for a country-sized set. */
class GridStationIndex(stations: List<ChargingStation>, private val cellDeg: Double = 0.05) :
    ChargingStationProvider {
    private val cells = HashMap<Long, MutableList<ChargingStation>>()

    val size = stations.size

    init {
        stations.forEach { cells.getOrPut(key(cell(it.lat), cell(it.lon))) { ArrayList() }.add(it) }
    }

    override fun stationsNear(lat: Double, lon: Double, radiusKm: Double): List<ChargingStation> {
        val dLat = radiusKm / Geo.KM_PER_DEGREE_LAT
        val dLon = radiusKm / (Geo.KM_PER_DEGREE_LAT * cos(Math.toRadians(lat)).coerceAtLeast(MIN_COS))
        val result = ArrayList<ChargingStation>()
        for (y in cell(lat - dLat)..cell(lat + dLat)) {
            for (x in cell(lon - dLon)..cell(lon + dLon)) {
                cells[key(y, x)]?.filterTo(result) { Geo.distanceKm(lat, lon, it.lat, it.lon) <= radiusKm }
            }
        }
        return result
    }

    private fun cell(deg: Double) = floor(deg / cellDeg).toInt()

    private fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xFFFFFFFFL)

    private companion object {
        const val MIN_COS = 0.01
    }
}
