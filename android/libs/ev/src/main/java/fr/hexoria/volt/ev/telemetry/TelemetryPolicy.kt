package fr.hexoria.volt.ev.telemetry

import kotlin.math.round

/** How precisely positions leave the phone. [PRECISE] needs its own opt-in, separate from telemetry itself. */
enum class LocationPrecision {
    /** No coordinates at all (speed, altitude and heading still sent). */
    NONE,

    /** Rounded to 0.01° (about 1 km). Default once telemetry is on. */
    COARSE,

    /** Full GPS precision, only after the dedicated opt-in. */
    PRECISE,
}

/**
 * Consent given in the telemetry screen. Telemetry is off unless [enabled]; it is never on by default, and the app
 * only offers it in test builds.
 */
data class TelemetryConsent(
    val enabled: Boolean = false,
    val location: LocationPrecision = LocationPrecision.COARSE,
    val version: Int = CURRENT_VERSION,
    val grantedAtMs: Long = 0L,
    /** Levels chosen by a tester of the programme; null for a phone set up by hand, which sends everything. */
    val levels: Set<ConsentLevel>? = null,
) {
    companion object {
        /** Raise when the collected data changes, so the app asks again. */
        const val CURRENT_VERSION = 1
        val OFF = TelemetryConsent()

        fun ofLevels(levels: Set<ConsentLevel>, atMs: Long) = TelemetryConsent(
            enabled = levels.isNotEmpty(),
            location = if (ConsentLevel.TRACE in levels) LocationPrecision.PRECISE else LocationPrecision.NONE,
            grantedAtMs = atMs,
            levels = levels,
        )
    }
}

/**
 * Cleans a record before it is written to disk: drops keys that could carry personal data or secrets, bounds strings,
 * lists and nesting, and applies [LocationPrecision] to `lat`/`lon`. Callers should not rely on it to hide data they
 * should not send in the first place; it is the last line of defence.
 */
object TelemetryPolicy {
    val TYPE = Regex("[a-z][a-z0-9_.]{0,47}")
    private val KEY = Regex("[A-Za-z][A-Za-z0-9_]{0,47}")

    /**
     * Key words refused whatever the value: names, places typed or saved by the driver, credentials, hardware ids.
     * Matched on whole words of the key (`snake_case` or `camelCase`), so `driving` is not refused for `vin`.
     */
    val DENIED_WORDS = setOf(
        "token", "secret", "password", "passwd", "pwd", "auth", "cookie", "apikey", "credential",
        "email", "mail", "phone", "address", "addr", "street", "postcode", "zip",
        "favorite", "favourite", "bookmark", "home", "work", "query", "search",
        "name", "firstname", "lastname", "username", "owner", "contact",
        "vin", "plate", "imei", "serial", "mac", "ssid", "bssid",
    )

    const val MAX_STRING = 160
    const val MAX_LONG_STRING = 16_384
    const val MAX_LIST = 256
    const val MAX_DEPTH = 3
    private const val COARSE_FACTOR = 100.0
    private val COORDINATES = setOf("lat", "lon")

    /** Keys whose string may be long (crash context only). */
    private val LONG_STRING_KEYS = setOf("stack", "breadcrumbs", "trace", "message")

    fun validType(type: String): Boolean = TYPE.matches(type)

    fun sanitize(fields: Map<String, Any?>, location: LocationPrecision): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(fields.size)
        for ((k, v) in fields) {
            when {
                !allowedKey(k) -> Unit
                k == "lat" || k == "lon" -> coordinate(v, location)?.let { out[k] = it }
                else -> out[k] = value(v, if (k in LONG_STRING_KEYS) MAX_LONG_STRING else MAX_STRING, 1)
            }
        }
        return out
    }

    private fun coordinate(v: Any?, location: LocationPrecision): Double? {
        val d = (v as? Number)?.toDouble()?.takeIf { it.isFinite() } ?: return null
        return when (location) {
            LocationPrecision.NONE -> null
            LocationPrecision.COARSE -> round(d * COARSE_FACTOR) / COARSE_FACTOR
            LocationPrecision.PRECISE -> d
        }
    }

    fun allowedKey(k: String): Boolean = KEY.matches(k) && words(k).none { it in DENIED_WORDS }

    private fun words(k: String): List<String> =
        k.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase().split('_').filter { it.isNotEmpty() }

    private fun value(v: Any?, maxString: Int, depth: Int): Any? = when (v) {
        null, is Boolean, is Number -> v
        is Enum<*> -> v.name
        is CharSequence -> v.toString().let { if (it.length > maxString) it.take(maxString) + "…" else it }
        is Map<*, *> -> if (depth >= MAX_DEPTH) null else nested(v, depth)
        is Iterable<*> -> if (depth >= MAX_DEPTH) null else v.take(MAX_LIST).map { value(it, MAX_STRING, depth + 1) }
        is Array<*> -> value(v.asList(), maxString, depth)
        is DoubleArray -> value(v.asList(), maxString, depth)
        else -> value(v.toString(), MAX_STRING, depth)
    }

    /** Nested maps never carry coordinates: only the top-level `lat`/`lon` follow [LocationPrecision]. */
    private fun nested(map: Map<*, *>, depth: Int): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>()
        for ((k, x) in map) {
            val key = k?.toString() ?: continue
            if (allowedKey(key) && key !in COORDINATES) m[key] = value(x, MAX_STRING, depth + 1)
        }
        return m
    }
}
