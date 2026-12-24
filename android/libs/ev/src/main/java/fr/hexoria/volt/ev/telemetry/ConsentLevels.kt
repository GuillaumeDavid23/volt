package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** What a tester may agree to send, each on its own (docs/volt/TESTERS.md). None is on by default. */
enum class ConsentLevel(val id: String) {
    /** Versions, phone model, crashes, freezes, fluidity, download errors. */
    TECH("tech"),

    /** Route and search times and failures, recalculations, Android Auto. No place, no typed word. */
    NAV("nav"),

    /** Predicted and real battery, consumption, vehicle, OBD2 readings. No position. */
    ENERGY("energy"),

    /** Positions during guidance. A separate agreement: [TraceGuard] still hides the ends of trips. */
    TRACE("trace"),

    /**
     * Extracts of trips kept a year on the private server to check each new energy model. Sends nothing more: it only
     * lets what [ENERGY] sends be kept longer, so it needs [ENERGY].
     */
    CORPUS("corpus"),
    ;

    companion object {
        fun parse(ids: Collection<String>): Set<ConsentLevel> = entries.filter { it.id in ids }.toSet()
    }
}

/**
 * The table of what each level may send. Same table as the server's `consent_levels.json`, which applies it again
 * (ConsentLevelsTest compares both). A type listed nowhere is not sent.
 */
object ConsentLevels {
    /** Raise when the wording or the content of a level changes: the tester is asked again. */
    const val TEXT_VERSION = 2

    private val ANY = ConsentLevel.entries.toSet() - ConsentLevel.CORPUS
    private val TECH = setOf(ConsentLevel.TECH)
    private val NAV = setOf(ConsentLevel.NAV)
    private val ENERGY = setOf(ConsentLevel.ENERGY)

    val TYPES: Map<String, Set<ConsentLevel>> =
        listOf(TelemetryTypes.SESSION_START, TelemetryTypes.SESSION_END, TelemetryTypes.QUEUE).associateWith { ANY } +
            listOf(
                TelemetryTypes.CRASH,
                TelemetryTypes.APP_EXIT,
                TelemetryTypes.PERF,
                TelemetryTypes.MEMORY,
                TelemetryTypes.GFX_ERROR,
                TelemetryTypes.ERROR,
                TelemetryTypes.DOWNLOAD_ERROR,
            ).associateWith { TECH } +
            listOf(
                TelemetryTypes.ROUTE_BUILT,
                TelemetryTypes.ROUTE_RECALC,
                TelemetryTypes.SEARCH_QUALITY,
                TelemetryTypes.AA_CONNECT,
                TelemetryTypes.AA_DISCONNECT,
            ).associateWith { NAV } +
            listOf(TelemetryTypes.TRIP_START, TelemetryTypes.TRIP_END).associateWith { NAV + ENERGY } +
            listOf(
                TelemetryTypes.VEHICLE,
                TelemetryTypes.ENERGY_SAMPLE,
                TelemetryTypes.ENERGY_PREDICTION,
                TelemetryTypes.ENERGY_CONTRIBUTIONS,
                TelemetryTypes.CHARGE_PLAN,
                TelemetryTypes.CALIBRATION,
                TelemetryTypes.WEATHER,
                TelemetryTypes.OBD_SAMPLE,
                TelemetryTypes.OBD_LINK,
            ).associateWith { ENERGY } +
            (TelemetryTypes.GPS to ENERGY + ConsentLevel.TRACE)

    /** Fields that need their own level, whatever the record. */
    val FIELDS: Map<String, ConsentLevel> =
        listOf("lat", "lon", "bearing_deg", "accuracy_m").associateWith { ConsentLevel.TRACE } +
            listOf("device_model", "android_sdk").associateWith { ConsentLevel.TECH } +
            listOf(
                "vehicle", "vehicle_profile", "usable_kwh", "effective_kwh", "capacity_source", "soh_pct",
                "applied_soh_pct", "heater", "soc_start_pct", "soc_end_pct", "est_soc_start_pct", "est_soc_end_pct",
                "soc_source", "driven_observed_kwh", "driven_predicted_kwh", "obd_paired",
                "vehicle_id", "powertrain", "fuel",
                "fuel_pred_l", "fuel_start_l", "fuel_end_l", "fuel_used_l", "fuel_source",
                "speed_mps", "alt_m", "accel_mps2", "temp_c", "soc_pred_end_pct",
            ).associateWith { ConsentLevel.ENERGY }

    /**
     * What a record that several levels may send (`session_start`, `trip_start`, `gps`...) says whichever of them was
     * chosen. A field of such a record found neither here nor in [FIELDS] is not sent: nobody was told about it.
     */
    val SHARED: Set<String> = setOf(
        "app_version", "version_code", "commit", "build_type", "flavor", "package", "emulator", "install",
        "crash_reports", "engine_version", "consent_version", "location", "reason", "sampled_out",
        "overflowed", "rejected", "dropped_full", "bytes_sent", "requests", "cpu_ms", "pending_kb",
        "period_s", "trip", "distance_m", "duration_ms", "remaining_m", "ended_by", "prediction_comparable",
        "resumed_from", "map_version", "car_screen", "nav",
    )

    /** [chosen] without what cannot stand alone. */
    fun coherent(chosen: Set<ConsentLevel>): Set<ConsentLevel> =
        if (ConsentLevel.ENERGY in chosen) chosen else chosen - ConsentLevel.CORPUS

    /** The tester's choice for the telemetry server; [erase] also deletes what the levels taken back sent. */
    fun choice(levels: Set<ConsentLevel>, atMs: Long, erase: Boolean): String = Json.write(
        mapOf(
            "levels" to levels.map {
                it.id
            },
            "t" to atMs,
            "text_version" to TEXT_VERSION,
            "erase" to erase,
        ),
    )

    /** [fields] without what [levels] do not cover; null when the whole record must not exist. */
    fun keep(type: String, fields: Map<String, Any?>, levels: Set<ConsentLevel>): Map<String, Any?>? {
        val senders = TYPES[type].orEmpty()
        if (senders.none { it in levels }) return null
        return fields.filterKeys { k ->
            FIELDS[k]?.let { it in levels } ?: (senders.size == 1 || k in SHARED)
        }
    }

    /** A record waiting on disk, under the new [levels] after one was withdrawn; null = delete it. */
    fun refilter(line: String, levels: Set<ConsentLevel>): String? = try {
        val record = MiniJson.parse(line) as Map<*, *>
        val fields = (record["f"] as Map<*, *>).mapKeys { it.key as String }
        keep(record["type"] as String, fields, levels)?.let { kept -> Json.write(record + ("f" to kept)) }
    } catch (@Suppress("SwallowedException", "TooGenericExceptionCaught") e: RuntimeException) {
        null // unreadable: what cannot be checked is not sent
    }
}
