package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.telemetry.Json
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.util.Locale

/**
 * The local file of [ArrivalCheck]s: one JSON object per line, newest last, at most [MAX_TRIPS]. Kept on the phone
 * only; [csv] is the anonymised export (no destination, no position, start time rounded to the hour).
 */
object ArrivalJournal {
    const val MAX_TRIPS = 200
    const val VERSION = 1
    private const val HOUR_MS = 3_600_000L

    /** [checks] plus [added], oldest dropped beyond [MAX_TRIPS]. */
    @JvmStatic
    fun append(checks: List<ArrivalCheck>, added: ArrivalCheck): List<ArrivalCheck> =
        (checks.filterNot { it.forecast.tripId == added.forecast.tripId } + added).takeLast(MAX_TRIPS)

    /** [checks] with the trip [updated] replaced in place (manual arrival level). */
    @JvmStatic
    fun replace(checks: List<ArrivalCheck>, updated: ArrivalCheck): List<ArrivalCheck> =
        checks.map { if (it.forecast.tripId == updated.forecast.tripId) updated else it }

    @JvmStatic
    fun format(checks: List<ArrivalCheck>): String = checks.joinToString("") { toLine(it) + "\n" }

    /** Unreadable lines are skipped: a damaged file never blocks the lab. */
    @JvmStatic
    fun parse(text: String): List<ArrivalCheck> =
        text.lineSequence().filter { it.isNotBlank() }.mapNotNull(::fromLine).toList().takeLast(MAX_TRIPS)

    fun toLine(c: ArrivalCheck): String {
        val f = c.forecast
        return Json.write(
            linkedMapOf(
                "v" to VERSION,
                "trip" to f.tripId,
                "started" to f.startedAtMs,
                "captured" to f.capturedAtMs,
                "destination" to f.destination,
                "km" to f.distanceKm,
                "departure" to level(f.departure),
                "central" to f.centralPercent,
                "prudent" to f.prudentPercent,
                "stops" to f.plannedStops,
                "basis" to f.basis,
                "engine" to f.engineVersion,
                "vehicle" to f.vehicleId,
                "outside_c" to f.outsideTempC,
                "outside_source" to f.outsideSource,
                "arrived" to c.arrivedAtMs,
                "arrival" to c.arrival?.let(::level),
                "plan_changed" to c.planChanged,
            ),
        )
    }

    fun fromLine(line: String): ArrivalCheck? = runCatching {
        @Suppress("UNCHECKED_CAST")
        val m = MiniJson.parse(line) as Map<String, Any?>
        val forecast = DepartureForecast(
            tripId = m["trip"] as String,
            startedAtMs = long(m["started"])!!,
            capturedAtMs = long(m["captured"])!!,
            destination = m["destination"] as? String,
            distanceKm = dbl(m["km"])!!,
            departure = level(m["departure"])!!,
            centralPercent = dbl(m["central"])!!,
            prudentPercent = dbl(m["prudent"]),
            plannedStops = long(m["stops"])!!.toInt(),
            basis = PredictionBasis.valueOf(m["basis"] as String),
            engineVersion = m["engine"] as String,
            vehicleId = m["vehicle"] as String,
            outsideTempC = dbl(m["outside_c"]),
            outsideSource = m["outside_source"] as? String,
        )
        ArrivalCheck(forecast, long(m["arrived"])!!, level(m["arrival"]), m["plan_changed"] == true)
    }.getOrNull()

    /** Anonymised CSV: no destination name, no coordinates, start rounded down to the hour. */
    @JvmStatic
    fun csv(checks: List<ArrivalCheck>): String = buildString {
        append("# VoltNav arrival checks: predicted at departure vs found at arrival\n")
        append("# error = real - predicted central, only for OBD2 or a level typed at the destination\n")
        append("# band = central +/- (central - prudent), an assumption\n")
        append(
            "started_hour_ms,km,vehicle,engine,basis,planned_stops,plan_changed,departure_pct,departure_origin," +
                "central_pct,prudent_pct,arrival_pct,arrival_measure,error_pts,within_band,counted,caveats," +
                "outside_c,outside_source\n",
        )
        for (c in checks) {
            val f = c.forecast
            val row = listOf(
                (f.startedAtMs / HOUR_MS * HOUR_MS).toString(),
                num(f.distanceKm, "%.0f"),
                f.vehicleId,
                f.engineVersion,
                f.basis.name,
                f.plannedStops.toString(),
                c.planChanged.toString(),
                num(f.departure.percent),
                f.departure.origin.name,
                num(f.centralPercent),
                num(f.prudentPercent),
                num(c.arrival?.percent),
                c.measure.name,
                num(c.errorPoints),
                c.withinBand?.toString() ?: "",
                c.counted.toString(),
                c.caveats.joinToString(" ") { it.name },
                num(f.outsideTempC),
                f.outsideSource ?: "",
            )
            append(row.joinToString(",") { it.replace(',', ' ') }).append('\n')
        }
    }

    private fun level(r: LevelReading) = linkedMapOf(
        "pct" to r.percent,
        "origin" to r.origin,
        "source" to r.source,
        "at" to r.readAtMs,
    )

    private fun level(v: Any?): LevelReading? {
        val m = v as? Map<*, *> ?: return null
        return LevelReading(
            dbl(m["pct"])!!,
            DataOrigin.valueOf(m["origin"] as String),
            TelemetrySource.valueOf(m["source"] as String),
            long(m["at"])!!,
        )
    }

    private fun dbl(v: Any?): Double? = (v as? Number)?.toDouble()

    private fun long(v: Any?): Long? = (v as? Number)?.toLong()

    private fun num(v: Double?, format: String = "%.1f") =
        v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, format, it) } ?: ""
}
