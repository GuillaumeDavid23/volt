package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.refuel.LocalTime
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class PlannedDepartureTest {
    private val paris = ZoneId.of("Europe/Paris")

    private fun ms(text: String) = LocalDateTime.parse(text).atZone(paris).toInstant().toEpochMilli()

    @Test
    fun theDayIsCountedOnTheCalendarNotInHours() {
        val now = ms("2030-01-07T23:50")
        assertEquals(ms("2030-01-07T23:55"), PlannedDeparture.at(now, 0, 23, 55, paris))
        assertEquals(ms("2030-01-08T06:30"), PlannedDeparture.at(now, 1, 6, 30, paris))
        assertEquals(1, PlannedDeparture.daysAhead(now, ms("2030-01-08T00:05"), paris))
        assertEquals(0, PlannedDeparture.daysAhead(now, ms("2030-01-07T23:59"), paris))
    }

    @Test
    fun aChangeOfHourKeepsTheClockTime() {
        // Summer time starts on 31 March 2030.
        val now = ms("2030-03-30T08:00")
        assertEquals(ms("2030-03-31T08:00"), PlannedDeparture.at(now, 1, 8, 0, paris))
        assertEquals(23 * 3_600_000L, PlannedDeparture.at(now, 1, 8, 0, paris) - now)
        assertEquals(ms("2030-03-31T03:30"), PlannedDeparture.at(now, 1, 2, 30, paris))
    }

    @Test
    fun hoursAreReadFromMonday() {
        assertEquals(LocalTime(1, 23 * 60 + 50), PlannedDeparture.localTime(ms("2030-01-07T23:50"), paris))
        assertEquals(LocalTime(7, 0), PlannedDeparture.localTime(ms("2030-01-13T00:00"), paris))
    }
}
