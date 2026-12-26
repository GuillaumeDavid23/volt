package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.net.URI
import java.util.Locale
import kotlin.math.roundToLong

/** A result of the optional online search complement (docs/volt/ONLINE_SEARCH.md). */
data class OnlineResult(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    /** The house number itself was found, not only the street. */
    val exact: Boolean,
    val source: String,
    /** Date of the source batch, null if the provider gives none. */
    val sourceDate: String?,
)

/** What the local search already found for the text, as the screen sees it. */
data class LocalOutcome(val results: Int, val hasExactAddress: Boolean)

/**
 * When the phone may ask the online service. Nothing leaves the phone unless the user switched the complement on;
 * then only a finished text (after the debounce) that the local search answered poorly is sent, never each key.
 */
object OnlineSearchPolicy {
    const val DEBOUNCE_MS = 250L
    const val MIN_QUERY_LENGTH = 3
    const val ENOUGH_LOCAL_RESULTS = 3
    const val MAX_RESULTS = 3

    /** The position sent is rounded to 0.01° (about 1 km): enough to rank, not a precise location. */
    const val POSITION_STEP_DEG = 0.01

    fun shouldAsk(query: String, local: LocalOutcome, enabled: Boolean, online: Boolean): Boolean {
        val text = query.trim()
        if (!enabled || !online) return false
        if (text.length < MIN_QUERY_LENGTH || text.startsWith("?")) return false
        val looksLikeAddress = text.any { it.isDigit() }
        return if (looksLikeAddress) !local.hasExactAddress else local.results < ENOUGH_LOCAL_RESULTS
    }

    fun roundPosition(deg: Double): Double = (deg / POSITION_STEP_DEG).roundToLong() * POSITION_STEP_DEG

    /** HTTPS only; plain HTTP only to this machine or the emulator's host, for the local prototype. */
    fun isAllowedEndpoint(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "https" -> !uri.host.isNullOrEmpty()
            "http" -> uri.host in LOCAL_HOSTS
            else -> false
        }
    }

    private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "10.0.2.2")
}

/** A result the local engines (map, address and place packs) already show. */
data class LocalPoint(val name: String, val lat: Double, val lon: Double)

/**
 * One search bar for every engine: an online result is dropped when a local engine already shows the same thing,
 * with the rules of the native merge (libs/search/volt/places_merge.cpp, docs/volt/DATA_CONTRACT.md §5): the same
 * address within 30 m, or the same name within 100 m. The local result is kept, as it works offline.
 */
object SearchDedup {
    const val SAME_ADDRESS_M = 30.0
    const val SAME_PLACE_M = 100.0

    fun dropKnown(online: List<OnlineResult>, local: List<LocalPoint>): List<OnlineResult> {
        val kept = mutableListOf<OnlineResult>()
        for (r in online) {
            val shown = local + kept.map { LocalPoint(it.name, it.lat, it.lon) }
            val known = shown.any { same(LocalPoint(r.name, r.lat, r.lon), it) }
            if (!known) kept += r
        }
        return kept
    }

    fun same(a: LocalPoint, b: LocalPoint): Boolean {
        val d = distanceM(a.lat, a.lon, b.lat, b.lon)
        val numberA = houseNumber(a.name)
        val numberB = houseNumber(b.name)
        return when {
            numberA != null || numberB != null -> numberA == numberB && d <= SAME_ADDRESS_M
            else -> d <= SAME_PLACE_M && fold(a.name) == fold(b.name)
        }
    }

    /**
     * The native merge's rule for a pack place the map also has (places_merge.cpp, NamesMatch within 250 m): the
     * engine then shows the map's row instead of the pack's, under another name. Same folded name, one inside the
     * other (5 letters or more), two words of 3 letters or more in common, or one when a name is a single word. The
     * words [typed] do not count: every row of « parking lyon » has them. With it typed, « Parking EFFIA Lyon St Leu »
     * and « Parking Saint-Leu » match (saint, leu); « Parking Lyon Jacobins » and « Parking EFFIA Lyon Hôtel de ville »
     * do not.
     */
    fun samePlaceRenamed(a: LocalPoint, b: LocalPoint, typed: Set<String> = emptySet()): Boolean {
        if (distanceM(a.lat, a.lon, b.lat, b.lon) > SAME_PLACE_RENAMED_M) return false
        val fa = fold(a.name)
        val fb = fold(b.name)
        if (fa.isEmpty() || fb.isEmpty()) return false
        if (fa == fb || inside(fa, fb) || inside(fb, fa)) return true
        val ta = words(fa, typed)
        val tb = words(fb, typed)
        val common = ta.count { it.length >= MIN_WORD && it in tb }
        return common >= 2 || (common == 1 && minOf(ta.size, tb.size) == 1)
    }

    /** The words of a folded name, « st » read as « saint », without the words [typed]. */
    private fun words(folded: String, typed: Set<String>) = folded.split(' ')
        .map { ABBREVIATIONS[it] ?: it }
        .filter { it !in typed }

    private val ABBREVIATIONS = mapOf("st" to "saint", "ste" to "sainte")

    private fun inside(short: String, long: String) = short.length >= MIN_INSIDE && long.contains(short)

    const val SAME_PLACE_RENAMED_M = 250.0
    private const val MIN_INSIDE = 5
    private const val MIN_WORD = 3

    /** House number at the start or the end of a comma-separated name ("12 Rue X" or "Rue X, 12"). */
    internal fun houseNumber(name: String): String? {
        val parts = name.split(',').map { it.trim() }
        val candidates = listOf(parts.first().substringBefore(' '), parts.last())
        return candidates.firstOrNull { it.isNotEmpty() && it.first().isDigit() }?.lowercase(Locale.ROOT)
    }

    fun fold(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val h = kotlin.math.sin(dp / 2).let { it * it } +
            kotlin.math.cos(p1) * kotlin.math.cos(p2) * kotlin.math.sin(dl / 2).let { it * it }
        return 2 * r * kotlin.math.asin(kotlin.math.sqrt(h))
    }
}

/** JSON of POST /v1/search. */
object OnlineSearchJson {
    fun request(query: String, lat: Double?, lon: Double?): String {
        val b = StringBuilder("{\"q\":").append(quote(query.trim()))
        if (lat != null && lon != null) {
            b.append(",\"lat\":").append(OnlineSearchPolicy.roundPosition(lat).format())
            b.append(",\"lon\":").append(OnlineSearchPolicy.roundPosition(lon).format())
        }
        return b.append(",\"limit\":").append(OnlineSearchPolicy.MAX_RESULTS).append('}').toString()
    }

    /** Parses a response; malformed entries are skipped, a malformed body gives an empty list. */
    fun results(json: String): List<OnlineResult> {
        val root = runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
        return (root["results"] as? List<*>).orEmpty().mapNotNull { r ->
            val m = r as? Map<*, *> ?: return@mapNotNull null
            val lat = (m["lat"] as? Number)?.toDouble() ?: return@mapNotNull null
            val lon = (m["lon"] as? Number)?.toDouble() ?: return@mapNotNull null
            val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
            OnlineResult(
                name = name,
                address = m["address"] as? String ?: "",
                lat = lat,
                lon = lon,
                exact = m["exact"] == true,
                source = m["source"] as? String ?: "",
                sourceDate = m["source_date"] as? String,
            )
        }.take(OnlineSearchPolicy.MAX_RESULTS)
    }

    private fun Double.format() = String.format(Locale.ROOT, "%.2f", this)

    private fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> b.append("\\\"")
                c == '\\' -> b.append("\\\\")
                c < ' ' -> b.append(String.format(Locale.ROOT, "\\u%04x", c.code))
                else -> b.append(c)
            }
        }
        return b.append('"').toString()
    }
}
