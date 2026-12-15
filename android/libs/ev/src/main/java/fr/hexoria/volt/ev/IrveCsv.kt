package fr.hexoria.volt.ev

import java.io.IOException
import java.io.OutputStream
import java.io.Reader
import java.util.Locale
import java.util.zip.GZIPOutputStream

/**
 * Builds the station pack read by [IrvePack] from the consolidated French IRVE CSV, on the phone.
 * Same rules and output format as `tools/volt/irve_pack.py`, so a pack downloaded in the app and the
 * bundled one are interchangeable. Keep both in sync.
 *
 * The CSV (about 130 MB) is read as a stream: only one aggregate per station stays in memory.
 */
object IrveCsv {
    /** Counters of one conversion, for logs and the settings screen. */
    data class Stats(val rows: Int, val stations: Int, val sourceDate: String)

    private const val PRICING_MAX = 80
    private const val DATE_LENGTH = 10

    /** Above this value `puissance_nominale` was published in W instead of kW. */
    private const val WATTS_THRESHOLD = 1000.0

    private val REQUIRED = listOf(
        "condition_acces",
        "id_station_itinerance",
        "consolidated_latitude",
        "consolidated_longitude",
        "puissance_nominale",
        "id_pdc_itinerance",
    )

    /**
     * Converts [csv] into a gzip pack written to [out] (not closed). [generated] is today's date (yyyy-MM-dd),
     * passed in so tests are reproducible.
     */
    @Throws(IOException::class)
    fun toPack(csv: Reader, out: OutputStream, generated: String): Stats {
        val reader = CsvReader(csv)
        val header = reader.readRecord()?.map { it.trim().removePrefix("") }
            ?: throw IOException("IRVE: empty file")
        val columns = header.withIndex().associate { (i, name) -> name to i }
        val missing = REQUIRED.filterNot { it in columns }
        if (missing.isNotEmpty()) throw IOException("IRVE: missing columns $missing")

        val stations = HashMap<String, Station>()
        var rows = 0
        var newest = ""
        val records = generateSequence { reader.readRecord() }.filterNot { it.size == 1 && it[0].isBlank() }
        for (record in records) {
            rows++
            val row = Row(columns, record)
            val station = accept(row, stations)
            if (station != null) {
                newest = maxOf(newest, row["datagouv_last_modified"])
                station.add(row)
            }
        }
        val sourceDate = newest.take(DATE_LENGTH)
        val kept = write(stations, out, sourceDate, generated)
        return Stats(rows, kept, sourceDate)
    }

    /** Public stations with a position only; the station aggregate for this row, or null to skip it. */
    private fun accept(row: Row, stations: MutableMap<String, Station>): Station? {
        val id = row["id_station_itinerance"]
        val lat = row["consolidated_latitude"].toDoubleOrNull()
        val lon = row["consolidated_longitude"].toDoubleOrNull()
        if (lat == null || lon == null || !usable(row, id, lat, lon)) return null
        return stations.getOrPut(id) {
            Station(
                lat = lat,
                lon = lon,
                network = clean(row["nom_enseigne"].ifEmpty { row["nom_operateur"] }),
                name = clean(row["nom_station"]),
                pricing = clean(row["tarification"]).take(PRICING_MAX),
            )
        }
    }

    private fun usable(row: Row, id: String, lat: Double, lon: Double) =
        row["condition_acces"].lowercase() == "accès libre" && id.isNotEmpty() &&
            lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

    private fun write(stations: Map<String, Station>, out: OutputStream, sourceDate: String, generated: String): Int {
        val gzip = GZIPOutputStream(out)
        val writer = gzip.bufferedWriter(Charsets.UTF_8)
        writer.write("# Volt IRVE pack v1\n")
        writer.write("# Source: fichier consolidé des bornes de recharge IRVE, transport.data.gouv.fr\n")
        writer.write("# Licence Ouverte / Open Licence 2.0 (Etalab)\n")
        writer.write("# Source last modified: $sourceDate; generated: $generated\n")
        var kept = 0
        for (id in stations.keys.sorted()) {
            val s = stations.getValue(id)
            if (s.kw <= 0 || s.connectors.isEmpty()) continue
            val card = when (s.card) {
                null -> ""
                true -> "1"
                false -> "0"
            }
            val line = listOf(
                id,
                String.format(Locale.ROOT, "%.5f", s.lat),
                String.format(Locale.ROOT, "%.5f", s.lon),
                formatKw(s.kw),
                s.connectors.sorted().joinToString(""),
                (s.points.size + s.pointsWithoutId).toString(),
                s.network,
                s.name,
                card,
                s.pricing,
            ).joinToString("\t")
            writer.write(line)
            writer.write("\n")
            kept++
        }
        // Finish the gzip stream without closing [out], which belongs to the caller.
        writer.flush()
        gzip.finish()
        return kept
    }

    internal fun clean(text: String): String = text.split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")

    internal fun powerKw(raw: String): Double? {
        val value = raw.trim().toDoubleOrNull() ?: return null
        return if (value >= WATTS_THRESHOLD) value / WATTS_THRESHOLD else value
    }

    private fun formatKw(kw: Double): String = if (kw == Math.floor(kw)) kw.toLong().toString() else kw.toString()

    private val WHITESPACE = Regex("\\s+")

    private class Row(private val columns: Map<String, Int>, private val record: List<String>) {
        operator fun get(name: String): String = columns[name]?.let { record.getOrNull(it) }?.trim().orEmpty()
    }

    private class Station(
        val lat: Double,
        val lon: Double,
        val network: String,
        val name: String,
        val pricing: String,
    ) {
        var kw = 0.0
        val connectors = sortedSetOf<Char>()
        val points = HashSet<String>()
        var pointsWithoutId = 0

        /** Null until a point says true or false; then true as soon as one point accepts bank cards. */
        var card: Boolean? = null

        fun add(row: Row) {
            powerKw(row["puissance_nominale"])?.let { if (it > kw) kw = it }
            for ((column, letter) in CONNECTOR_COLUMNS) {
                if (row[column].lowercase() == "true") connectors += letter
            }
            val point = row["id_pdc_itinerance"]
            if (point.isEmpty()) pointsWithoutId++ else points += point
            when (row["paiement_cb"].lowercase()) {
                "true" -> card = true
                "false" -> card = card ?: false
            }
        }
    }

    // Letters read back by IrvePack.parse.
    private val CONNECTOR_COLUMNS = listOf(
        "prise_type_combo_ccs" to 'C',
        "prise_type_2" to 'T',
        "prise_type_chademo" to 'H',
    )
}
