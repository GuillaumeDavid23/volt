package fr.hexoria.volt.ev.ui

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class HumanTimeTest {
    private val paris = ZoneId.of("Europe/Paris")

    private fun ms(text: String, zone: ZoneId = paris) =
        ZonedDateTime.of(LocalDateTime.parse(text), zone).toInstant().toEpochMilli()

    private fun of(at: String, now: String, zone: ZoneId = paris) = HumanTime.of(ms(at, zone), ms(now, zone), zone)

    @Test
    fun underAMinuteIsJustNow() {
        assertEquals(HumanTime.JustNow, of("2026-12-18T10:06:00", "2026-12-18T10:06:00"))
        assertEquals(HumanTime.JustNow, of("2026-12-18T10:06:00", "2026-12-18T10:06:59"))
        // Clock tolerance: a few seconds in the future is still now.
        assertEquals(HumanTime.JustNow, of("2026-12-18T10:06:30", "2026-12-18T10:06:00"))
    }

    @Test
    fun minutesFromOneToFiftyNine() {
        assertEquals(HumanTime.MinutesAgo(1), of("2026-12-18T10:06:00", "2026-12-18T10:07:00"))
        assertEquals(HumanTime.MinutesAgo(15), of("2026-12-18T10:06:00", "2026-12-18T10:21:30"))
        assertEquals(HumanTime.MinutesAgo(59), of("2026-12-18T10:06:00", "2026-12-18T11:05:59"))
    }

    @Test
    fun fromAnHourOnTheClockTimeOfToday() {
        val at = LocalDateTime.parse("2026-12-18T10:06:00")
        assertEquals(HumanTime.Today(at), of("2026-12-18T10:06:00", "2026-12-18T11:06:00"))
        assertEquals(HumanTime.Today(at), of("2026-12-18T10:06:00", "2026-12-18T23:59:59"))
    }

    @Test
    fun theDayChangesAtLocalMidnightNotAfter24Hours() {
        // 40 min ago across midnight stays in minutes.
        assertEquals(HumanTime.MinutesAgo(40), of("2026-12-17T23:30:00", "2026-12-18T00:10:00"))
        val late = LocalDateTime.parse("2026-12-17T22:00:00")
        assertEquals(HumanTime.Yesterday(late), of("2026-12-17T22:00:00", "2026-12-18T00:10:00"))
        val morning = LocalDateTime.parse("2026-12-17T10:06:00")
        // The real case: « il y a 1680 min » becomes « Hier à 10:06 » (28 h later).
        assertEquals(HumanTime.Yesterday(morning), of("2026-12-17T10:06:00", "2026-12-18T14:06:00"))
    }

    @Test
    fun olderDaysShowTheDateAndTheYearOnlyWhenItDiffers() {
        val dec = LocalDateTime.parse("2026-12-16T10:06:00")
        assertEquals(HumanTime.OnDate(dec, otherYear = false), of("2026-12-16T10:06:00", "2026-12-18T09:00:00"))
        val last = LocalDateTime.parse("2025-12-30T10:06:00")
        assertEquals(HumanTime.OnDate(last, otherYear = true), of("2025-12-30T10:06:00", "2026-01-02T09:00:00"))
    }

    @Test
    fun theLocalZoneDecidesTheDay() {
        val utc = ZoneId.of("UTC")
        val tokyo = ZoneId.of("Asia/Tokyo")
        // 2026-12-17T23:00Z is still the 17th in UTC but already the 18th at 08:00 in Tokyo.
        val at = ms("2026-12-17T23:00:00", utc)
        val now = ms("2026-12-18T10:00:00", utc)
        assertEquals(HumanTime.Yesterday(LocalDateTime.parse("2026-12-17T23:00:00")), HumanTime.of(at, now, utc))
        assertEquals(HumanTime.Today(LocalDateTime.parse("2026-12-18T08:00:00")), HumanTime.of(at, now, tokyo))
    }

    @Test
    fun aDateFarInTheFutureIsNotNow() {
        val at = LocalDateTime.parse("2026-12-20T10:00:00")
        assertEquals(HumanTime.OnDate(at, otherYear = false), of("2026-12-20T10:00:00", "2026-12-18T10:00:00"))
    }
}
