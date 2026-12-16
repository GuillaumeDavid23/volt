package fr.hexoria.volt.ev.obd

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Timestamped OBD2 readings as CSV, one line per decoded value or link event, for analysis after a trip.
 * No position, no adapter address, no VIN: only what the battery said and when.
 */
object ObdCsv {
    const val HEADER =
        "time_utc,epoch_ms,session,profile,kind,signal,value,unit,confidence,origin,request,feeds_navigation,detail"

    fun reading(r: ObdReading, session: String, profileId: String, feedsNavigation: Boolean): String = row(
        r.timestampMs, session, profileId, "reading", r.signal.name,
        String.format(Locale.ROOT, "%.3f", r.value), r.signal.unit, r.confidence.name, r.origin.name, r.requestId,
        feedsNavigation.toString(), "",
    )

    fun event(timestampMs: Long, session: String, profileId: String, event: String, detail: String?): String =
        row(timestampMs, session, profileId, "event", event, "", "", "", "", "", "", ObdLog.anonymise(detail.orEmpty()))

    private fun row(timestampMs: Long, vararg fields: String): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(timestampMs))
        return (listOf(iso, timestampMs.toString()) + fields).joinToString(",") { escape(it) }
    }

    private fun escape(s: String): String = if (s.any { it in SPECIAL }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private const val SPECIAL = ",\"\n\r"
}
