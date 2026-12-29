package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.net.URI
import java.util.Locale
import kotlin.math.roundToLong

/** What the local search already found for the text, as the screen sees it. */
data class LocalOutcome(val results: Int, val hasExactAddress: Boolean)

/**
 * When the phone may ask the online service. Nothing leaves the phone unless the user switched it on; then the
 * text the search runs (after the screen's debounce, never each key) goes at the same time as the local search.
 */
object OnlineSearchPolicy {
    const val DEBOUNCE_MS = 250L
    const val MIN_QUERY_LENGTH = 3
    const val ENOUGH_LOCAL_RESULTS = 3
    const val MAX_RESULTS = 5

    /**
     * The position sent is rounded to 0.05° (a zone of about 20 km²): enough to rank, not a precise location
     * (Google Play counts an area under 3 km² as precise).
     */
    const val POSITION_STEP_DEG = 0.05

    /** Online first: the text is sent with the local search, whatever it finds. */
    fun shouldAskAtStart(query: String, enabled: Boolean, online: Boolean): Boolean {
        val text = query.trim()
        return enabled && online && text.length >= MIN_QUERY_LENGTH && !text.startsWith("?")
    }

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

    /** VoltNav's relay. It answers the app only once its logs were read and the privacy policy is online. */
    const val DEFAULT_ENDPOINT = "https://volt.hexoria.fr/search/v1/search"

    /** A service is asked whether it answers at most this often, and is taken as answering this long. */
    const val PROBE_EVERY_MS = 6 * 60 * 60 * 1000L
    const val READY_FOR_MS = 24 * 60 * 60 * 1000L

    /** The health address beside the search one (no query, no position, nothing of the user). */
    fun healthUrl(endpoint: String): String? =
        endpoint.trim().takeIf { it.endsWith(SEARCH_PATH) }?.let { it.dropLast(SEARCH_PATH.length) + "/healthz" }

    /** The service answers only when /healthz says so in its JSON; a 404 page or a captive portal does not. */
    fun isHealthy(status: Int, body: String): Boolean =
        status == HTTP_OK && (runCatching { MiniJson.parse(body) }.getOrNull() as? Map<*, *>)?.get("ok") == true

    fun shouldProbe(lastProbeMs: Long, nowMs: Long): Boolean = lastProbeMs <= 0 || nowMs - lastProbeMs >= PROBE_EVERY_MS

    fun isReady(lastOkMs: Long, nowMs: Long): Boolean = lastOkMs > 0 && nowMs - lastOkMs in 0..READY_FOR_MS

    /**
     * From the start of a search to its online rows on screen, connection, sending and reading included: past it,
     * the answer is dropped (the relay gives the IGN 1.5 s of it).
     */
    const val TOTAL_BUDGET_MS = 2_000L

    /** What is left of [TOTAL_BUDGET_MS] for a search started at [startMs]; 0 or less = too late, drop it. */
    fun remainingMs(startMs: Long, nowMs: Long): Long = TOTAL_BUDGET_MS - (nowMs - startMs)

    private const val SEARCH_PATH = "/v1/search"
    private const val HTTP_OK = 200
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
