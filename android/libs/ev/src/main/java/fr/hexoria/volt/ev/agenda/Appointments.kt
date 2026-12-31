package fr.hexoria.volt.ev.agenda

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** An event as the calendar of the phone gives it. */
data class CalendarEvent(
    val title: String?,
    val location: String?,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean = false,
    /** Cancelled, or declined by the owner of the phone. */
    val off: Boolean = false,
)

/** An event with somewhere to go. */
data class Appointment(
    val title: String,
    val place: AppointmentPlace,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean,
) {
    /** The hour to be there for: none for a whole day, nor for what already started. */
    fun arriveByMs(nowMs: Long): Long? = startMs.takeIf { !allDay && it > nowMs }
}

object Appointments {
    /** As far ahead as a departure can be chosen. */
    const val DAYS_AHEAD = 14
    const val MAX_SHOWN = 3
    private const val SOON_MS = 12 * 3_600_000L

    /** The next events with a place, soonest first; the same one in two calendars counts once. */
    fun upcoming(events: List<CalendarEvent>, nowMs: Long, zone: ZoneId): List<Appointment> = events
        .filter { !it.off }
        .mapNotNull { e ->
            val place = AppointmentPlace.parse(e.location) ?: return@mapNotNull null
            val start = if (e.allDay) localDay(e.startMs, zone) else e.startMs
            val end = if (e.allDay) localDay(e.endMs, zone) else e.endMs
            Appointment(e.title?.trim().orEmpty().ifEmpty { place.query }, place, start, end, e.allDay)
        }
        .filter { it.endMs > nowMs }
        .sortedBy { it.startMs }
        .distinctBy { Triple(it.title, it.place, it.startMs) }

    /** The one worth a shortcut on the map itself: an hour is set, less than half a day away, and not over. */
    fun soon(appointments: List<Appointment>, nowMs: Long): Appointment? =
        appointments.firstOrNull { !it.allDay && it.endMs > nowMs && it.startMs - nowMs <= SOON_MS }

    /** Calendars keep whole days at midnight UTC, whatever the time zone of the phone. */
    private fun localDay(utcMs: Long, zone: ZoneId): Long {
        val day = Instant.ofEpochMilli(utcMs).atOffset(ZoneOffset.UTC)
        val text = listOf(day.year, day.monthValue, day.dayOfMonth).joinToString("-") { it.toString().padStart(2, '0') }
        return LocalDate.parse(text).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
