package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.refuel.LocalTime
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A departure chosen as a day from today on and a time read on a clock, in the time zone of the driver. */
object PlannedDeparture {
    /** Guidance started this close to the chosen time is that trip: what was worked out for it still holds. */
    const val SAME_TRIP_MS = 15 * 60_000L

    private const val MIN_PER_H = 60

    /** [days] after the day of [nowMs], at [hour]:[minute]; a time skipped by summer time moves on by the hour. */
    @JvmStatic
    fun at(nowMs: Long, days: Int, hour: Int, minute: Int, zone: ZoneId): Long =
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate().plusDays(days.toLong())
            .atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    /** Days between the one of [nowMs] and the one of [ms]: 0 today, 1 tomorrow. */
    @JvmStatic
    fun daysAhead(nowMs: Long, ms: Long, zone: ZoneId): Int = ChronoUnit.DAYS.between(
        Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate(),
        Instant.ofEpochMilli(ms).atZone(zone).toLocalDate(),
    ).toInt()

    /** [ms] as the opening hours are read. */
    @JvmStatic
    fun localTime(ms: Long, zone: ZoneId): LocalTime =
        Instant.ofEpochMilli(ms).atZone(zone).run { LocalTime(dayOfWeek.value, hour * MIN_PER_H + minute) }
}
