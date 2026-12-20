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
