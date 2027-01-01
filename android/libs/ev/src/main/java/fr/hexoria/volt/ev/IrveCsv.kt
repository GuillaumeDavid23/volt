package fr.hexoria.volt.ev

import java.io.IOException
import java.io.OutputStream
import java.io.Reader
import java.io.Writer
import java.math.BigDecimal
import java.math.MathContext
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

    /** Longer hours are left out rather than cut: half of them would say closed where it is open. */
    private const val HOURS_MAX = 400
    private const val DATE_LENGTH = 10

    /** Country and operator at the head of a station id. */
    private const val OPERATOR = 5

    /**
     * Electra (declared open to all in its own file on data.gouv.fr, 27/12/2026) and IONITY (same, under its former
     * ids): QualiCharge publishes both as « Accès réservé ».
     */
    private val OPEN_TO_ALL = setOf("FRELC", "FRIOY")

    /** Former ids of the same stations: left out as soon as the new ones are there. */
    private val FORMER_IDS = mapOf("FRION" to "FRIOY")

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
     * Converts [csv] into a gzip pack written to [out], then closes [out] (this releases the native deflater).
     * [generated] is today's date (yyyy-MM-dd), passed in so tests are reproducible.
     *
     * Throws on a structurally broken file: missing columns, a row with fewer fields than the header
     * (the Python script fails on those too) or end of file inside quotes. Both usually mean a cut download.
     */
    @Throws(IOException::class)
    fun toPack(csv: Reader, out: OutputStream, generated: String): Stats {
        val reader = CsvReader(csv)
        val columns = readColumns(reader)
        val stations = HashMap<String, Station>()
        var rows = 0
        var newest = ""
        val records = generateSequence { reader.readRecord() }.filterNot { it.size == 1 && it[0].isBlank() }
        for (record in records) {
            rows++
            if (record.size < columns.size) {
                throw IOException("IRVE: row $rows has ${record.size} fields instead of ${columns.size}")
            }
            val row = Row(columns, record)
            val station = accept(row, stations)
            if (station != null) {
                newest = maxOf(newest, row["datagouv_last_modified"])
                station.add(row)
            }
        }
        val sourceDate = newest.take(DATE_LENGTH)
        val kept = GZIPOutputStream(out).bufferedWriter(Charsets.UTF_8).use {
            write(stations, it, sourceDate, generated)
        }
        return Stats(rows, kept, sourceDate)
    }

    private fun readColumns(reader: CsvReader): Map<String, Int> {
        val header = reader.readRecord()?.map { it.trim().removePrefix("\uFEFF") }
            ?: throw IOException("IRVE: empty file")
        val columns = header.withIndex().associate { (i, name) -> name to i }
        val missing = REQUIRED.filterNot { it in columns }
        if (missing.isNotEmpty()) throw IOException("IRVE: missing columns $missing")
        return columns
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
                network = network(row),
                name = clean(row["nom_station"]),
                pricing = takeCodePoints(clean(row["tarification"]), PRICING_MAX),
                town = clean(row["consolidated_commune"]).ifEmpty {
                    AddressTown.of(clean(row["adresse_station"])).orEmpty()
                },
            )
        }
    }

    private fun usable(row: Row, id: String, lat: Double, lon: Double) =
        isOpen(row, id) && id.isNotEmpty() && lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)

    private fun isOpen(row: Row, id: String): Boolean = when (row["condition_acces"].lowercase()) {
        "accès libre" -> true
        "accès réservé" -> id.take(OPERATOR) in OPEN_TO_ALL && row["paiement_cb"].lowercase() == "true"
        else -> false
    }

    /** The brand, or the operator when the brand is a reference (« 692 ») or only repeats the name of the station. */
    private fun network(row: Row): String {
        val brand = clean(row["nom_enseigne"])
        val operator = clean(row["nom_operateur"])
        val name = clean(row["nom_station"]).lowercase()
        val first = operator.substringBefore(' ')
        return when {
            brand.none { it.isLetter() } -> operator
            name.isEmpty() || operator.isEmpty() || name !in brand.lowercase() -> brand
            brand.lowercase().startsWith(first.lowercase()) -> first
            else -> operator.takeIf { brand.lowercase() == name } ?: brand
        }
    }

    private fun write(stations: Map<String, Station>, writer: Writer, sourceDate: String, generated: String): Int {
        writer.write("# Volt IRVE pack v1\n")
        writer.write("# Source: fichier consolidé des bornes de recharge IRVE, transport.data.gouv.fr\n")
        writer.write("# Licence Ouverte / Open Licence 2.0 (Etalab)\n")
        writer.write("# Source last modified: $sourceDate; generated: $generated\n")
        var kept = 0
        val operators = stations.keys.mapTo(HashSet()) { it.take(OPERATOR) }
        for (id in stations.keys.sorted()) {
            val s = stations.getValue(id)
            val replaced = FORMER_IDS[id.take(OPERATOR)] in operators
            if (replaced || s.kw <= 0 || s.connectors.isEmpty()) continue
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
                s.town,
                s.hours.orEmpty(),
                (s.fastPoints.size + s.fastWithoutId).toString(),
                ChargerDoubt.letters(IrveDoubts.of(id, s.updated, s.published, sourceDate)),
            ).joinToString("\t")
            writer.write(line)
            writer.write("\n")
            kept++
        }
        return kept
    }

    /** Python's `" ".join(text.split())`: any Unicode space, including no-break spaces, collapses to one. */
    internal fun clean(raw: String): String {
        val text = AddressTown.repaired(raw)
        val out = StringBuilder(text.length)
        var pendingSpace = false
        for (c in text) {
            if (c.isWhitespace() || c == NEXT_LINE) {
                pendingSpace = out.isNotEmpty()
            } else {
                if (pendingSpace) out.append(' ')
                pendingSpace = false
                out.append(c)
            }
        }
        return out.toString()
    }

    /** Python's `text[:n]`, which counts code points, not UTF-16 units. */
    internal fun takeCodePoints(text: String, n: Int): String =
        if (text.codePointCount(0, text.length) <= n) text else text.substring(0, text.offsetByCodePoints(0, n))

    internal fun powerKw(raw: String): Double? {
        val value = raw.trim().toDoubleOrNull() ?: return null
        return if (value >= WATTS_THRESHOLD) value / WATTS_THRESHOLD else value
    }

    /** Python's `f"{kw:g}"`: 6 significant digits, no trailing zeros (kW values never reach exponent form). */
    internal fun formatKw(kw: Double): String =
        BigDecimal(kw).round(MathContext(SIGNIFICANT_DIGITS)).stripTrailingZeros().toPlainString()

    private const val NEXT_LINE = '\u0085'
    private const val SIGNIFICANT_DIGITS = 6

    private class Row(private val columns: Map<String, Int>, private val record: List<String>) {
        operator fun get(name: String): String = columns[name]?.let { record.getOrNull(it) }?.trim().orEmpty()
    }

    private class Station(
        val lat: Double,
        val lon: Double,
        val network: String,
        val name: String,
        val pricing: String,
        val town: String,
    ) {
        var kw = 0.0
        val connectors = sortedSetOf<Char>()
        val points = HashSet<String>()
        var pointsWithoutId = 0
        val fastPoints = HashSet<String>()
        var fastWithoutId = 0

        /** Null until a point says true or false; then true as soon as one point accepts bank cards. */
        var card: Boolean? = null

        /** Of every point; empty when they do not agree. */
        var hours: String? = null

        /** Newest `date_maj` and `datagouv_last_modified` of its points (yyyy-MM-dd), for [IrveDoubts]. */
        var updated = ""
        var published = ""

        fun add(row: Row) {
            val power = powerKw(row["puissance_nominale"]) ?: 0.0
            if (power > kw) kw = power
            for ((column, letter) in CONNECTOR_COLUMNS) {
                if (row[column].lowercase() == "true") connectors += letter
            }
            val point = row["id_pdc_itinerance"]
            val fast = power >= ChargingStation.FAST_KW
            if (point.isEmpty()) {
                pointsWithoutId++
                if (fast) fastWithoutId++
            } else {
                points += point
                if (fast) fastPoints += point
            }
            val said = clean(row["horaires"]).takeIf { it.codePointCount(0, it.length) <= HOURS_MAX }.orEmpty()
            hours = if (hours == null || hours == said) said else ""
            updated = maxOf(updated, row["date_maj"].take(DATE_LENGTH))
            published = maxOf(published, row["datagouv_last_modified"].take(DATE_LENGTH))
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
