package fr.hexoria.volt.ev.toll

import java.time.Instant
import java.time.ZoneId

/** French time at a station: the tolls that change with the hour follow it, wherever the phone is set. */
object TollClock {
    private val PARIS = ZoneId.of("Europe/Paris")
    private const val MS = 1000.0
    private const val MIN_PER_HOUR = 60

    /** The clock [timeS] after [departMs]. */
    fun at(departMs: Long, timeS: Double): TollMoment {
        val t = Instant.ofEpochMilli(departMs + (timeS * MS).toLong()).atZone(PARIS)
        return TollMoment(t.year, t.monthValue, t.dayOfMonth, t.dayOfWeek.value, t.hour * MIN_PER_HOUR + t.minute)
    }
}
