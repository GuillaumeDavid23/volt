package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Test

class TripTimesTest {
    @Test
    fun noChargeIsDrivingOnly() {
        val r = TripTimes.remaining(1_000L, 600, emptyList())
        assertEquals(Remaining(600, 0, 600, 601_000L), r)
    }

    @Test
    fun royanArrivalIncludesCharging() {
        // Field report: 7 h 25 of driving left plus 2 h 17 of charging must give 9 h 42, not 7 h 25.
        val now = 0L
        val r = TripTimes.remaining(now, 7 * 3600L + 25 * 60, listOf(40 * 60L, 52 * 60L, 45 * 60L))
        assertEquals(137 * 60L, r.chargeSeconds)
        assertEquals(9 * 3600L + 42 * 60, r.totalSeconds)
        assertEquals(r.totalSeconds * 1000, r.arrivalMs)
    }

    @Test
    fun negativeValuesCountAsZero() {
        val r = TripTimes.remaining(5_000L, -10, listOf(-3, 60))
        assertEquals(Remaining(0, 60, 60, 65_000L), r)
    }
}
