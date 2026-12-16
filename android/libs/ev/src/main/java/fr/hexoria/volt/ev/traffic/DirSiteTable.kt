package fr.hexoria.volt.ev.traffic

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Counting-station table of the DIR speed feed (`refDir.csv`, `;`-separated, Lambert-93 coordinates).
 * A station with start and end coordinates becomes a directed linear location; a station with only a
 * start point gets [EventDirection.UNKNOWN] (its speed cannot be attributed to one carriageway); a
 * station without coordinates is absent from the result and its speeds are ignored.
 */
object DirSiteTable {
    /** For the provider: a file without the expected columns is invalid and must not replace the stored one. */
    fun parseStrict(bytes: ByteArray): Map<String, TrafficLocation> {
        val text = bytes.toString(Charsets.UTF_8)
        val header = text.lineSequence().firstOrNull()?.lowercase().orEmpty()
        if (listOf("code_pme", "x_deb", "y_deb").any { it !in header }) {
            throw TrafficFormatException("Unexpected site table header")
        }
        return parse(text)
    }

    fun parse(csv: String): Map<String, TrafficLocation> {
        val lines = csv.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return emptyMap()
        val header = lines.first().split(';').map { it.trim().lowercase() }
        fun col(name: String) = header.indexOf(name)
        val id = col("code_pme")
        val axe = col("axe")
        val xd = col("x_deb")
        val yd = col("y_deb")
        val xf = col("x_fin")
        val yf = col("y_fin")
        if (listOf(id, xd, yd).any { it < 0 }) return emptyMap()

        val columns = Columns(id, axe, xd, yd, xf, yf)
        return lines.drop(1).mapNotNull { parseRow(it, header.size, columns) }.toMap()
    }

    private data class Columns(val id: Int, val axe: Int, val xd: Int, val yd: Int, val xf: Int, val yf: Int)

    private fun parseRow(line: String, headerSize: Int, c: Columns): Pair<String, TrafficLocation>? {
        val raw = line.split(';')
        // Observed on 16/12/2026: data rows have one field less than the header (19 vs 20), the
        // missing one being among the first columns. Columns after `source` are right-aligned.
        val missing = (headerSize - raw.size).coerceIn(0, 1)
        val f = if (missing == 0) raw else raw.take(2) + List(missing) { "" } + raw.drop(2)
        fun num(i: Int) = f.getOrNull(i)?.trim()?.toDoubleOrNull()
        val siteId = f.getOrNull(c.id)?.trim().orEmpty()
        val start = point(num(c.xd), num(c.yd))
        if (siteId.isEmpty() || start == null) return null
        val end = point(num(c.xf), num(c.yf))?.takeIf { TrafficMatcher.distanceM(start, it) > MIN_LINEAR_LENGTH_M }
        val ref = f.getOrNull(c.axe)?.trim()?.takeIf { it.isNotEmpty() }?.let(Datex2Parser::normaliseRoadRef)
        val location = if (end != null) {
            TrafficLocation(listOf(start, end), ref, EventDirection.ALONG)
        } else {
            TrafficLocation(listOf(start), ref, EventDirection.UNKNOWN)
        }
        return siteId to location
    }

    private const val MIN_LINEAR_LENGTH_M = 20.0

    private fun point(x: Double?, y: Double?): GeoPoint? {
        if (x == null || y == null) return null
        val p = Lambert93.toWgs84(x, y)
        // Metropolitan France and Corsica: anything else is a unit or projection error in the table.
        return p.takeIf { it.lat in 41.0..51.5 && it.lon in -5.5..10.0 }
    }
}

/** Lambert-93 (EPSG:2154) to WGS84, IGN algorithms ALG0004/ALG0001. RGF93 and WGS84 differ by < 1 m. */
object Lambert93 {
    private const val N = 0.7256077650
    private const val C = 11_754_255.426
    private const val XS = 700_000.0
    private const val YS = 12_655_612.050
    private const val LON0_DEG = 3.0
    private const val E = 0.0818191910428158
    private const val EPSILON = 1e-11
    private const val MAX_ITERATIONS = 20

    fun toWgs84(x: Double, y: Double): GeoPoint {
        val dx = x - XS
        val dy = YS - y
        val r = sqrt(dx * dx + dy * dy)
        val gamma = atan(dx / dy)
        val lon = Math.toRadians(LON0_DEG) + gamma / N
        val latIso = -1.0 / N * ln(abs(r / C))
        var phi = 2 * atan(exp(latIso)) - Math.PI / 2
        repeat(MAX_ITERATIONS) {
            val es = E * sin(phi)
            val next = 2 * atan(((1 + es) / (1 - es)).pow(E / 2) * exp(latIso)) - Math.PI / 2
            if (abs(next - phi) < EPSILON) return GeoPoint(Math.toDegrees(next), Math.toDegrees(lon))
            phi = next
        }
        return GeoPoint(Math.toDegrees(phi), Math.toDegrees(lon))
    }
}
