package fr.hexoria.volt.ev.telemetry

/**
 * Event types of the test telemetry, with their sampling interval. The contract (fields, units) is in
 * docs/volt/TEST_TELEMETRY.md; the server accepts any type matching [TelemetryPolicy.TYPE], so a new type needs no
 * server change, only a line in that document.
 *
 * Units: SI or explicit suffix in the field name (`_kwh`, `_wh_km`, `_pct`, `_c`, `_kw`, `_ms`, `_mps`, `_m`).
 */
object TelemetryTypes {
    // Lifecycle
    const val SESSION_START = "session_start"
    const val SESSION_END = "session_end"
    const val CONSENT = "consent"
    const val TRIP_START = "trip_start"
    const val TRIP_END = "trip_end"

    // Position and motion
    const val GPS = "gps"

    // Energy (published by the energy engine)
    const val VEHICLE = "vehicle"
    const val ENERGY_SAMPLE = "energy_sample"
    const val ENERGY_PREDICTION = "energy_prediction"
    const val ENERGY_CONTRIBUTIONS = "energy_contrib"
    const val CALIBRATION = "calibration"
    const val WEATHER = "weather"

    // OBD2
    const val OBD_SAMPLE = "obd_sample"
    const val OBD_LINK = "obd_link"

    // Navigation
    const val ROUTE_BUILT = "route_built"
    const val ROUTE_RECALC = "route_recalc"
    const val CHARGE_PLAN = "charge_plan"

    /** One search: how long, how many results, which rank was chosen. Never the words typed. */
    const val SEARCH_QUALITY = "search_quality"

    // Android Auto
    const val AA_CONNECT = "aa_connect"
    const val AA_DISCONNECT = "aa_disconnect"

    // Health
    const val PERF = "perf"
    const val MEMORY = "memory"
    const val GFX_ERROR = "gfx_error"
    const val ERROR = "error"
    const val CRASH = "crash"
    const val APP_EXIT = "app_exit"
    const val QUEUE = "queue"

    /** A map, a pack or an update that failed to download: what and why, never where the driver is. */
    const val DOWNLOAD_ERROR = "download_error"

    /** Minimum interval between two events of a type (ms); 0 = every event. Faster events are dropped and counted. */
    val MIN_INTERVAL_MS: Map<String, Long> = mapOf(
        GPS to 1_000L,
        VEHICLE to 10_000L,
        ENERGY_SAMPLE to 5_000L,
        ENERGY_PREDICTION to 15_000L,
        ENERGY_CONTRIBUTIONS to 60_000L,
        OBD_SAMPLE to 1_000L,
        WEATHER to 300_000L,
        PERF to 10_000L,
        MEMORY to 60_000L,
        GFX_ERROR to 5_000L,
        ERROR to 1_000L,
    )

    fun minIntervalMs(type: String): Long = MIN_INTERVAL_MS[type] ?: 0L
}
