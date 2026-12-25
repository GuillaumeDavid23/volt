package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeDepartureTest {
    private val start = 1_000_000_000L
    private var now = start
    private var departure = ChargeDeparture(start)

    private fun fix(speed: Double, afterMs: Long = 1000L, lat: Double = 48.0, percent: Double? = 9.0) {
        now += afterMs
        departure.onFix(LevelWatch.Fix(now, lat, 2.0, speed), percent)
    }

    private fun restart() {
        departure = ChargeDeparture.decode(departure.encode(), start)
    }

    @Test
    fun `a car standing at the charger has not left`() {
        repeat(20) { fix(0.0, 60_000L) }
        fix(10.0)
        fix(10.0)
        fix(0.0)
        fix(10.0)
        assertNull(departure.leftAtMs)
        restart()
        fix(0.0, 30 * 60_000L)
        assertNull(departure.leftAtMs)
    }

    @Test
    fun `the departure is kept until it is used and through a restart`() {
        fix(0.0)
        fix(10.0)
        val left = now
        repeat(60) { fix(12.0, percent = 8.0) }
        assertEquals(left, departure.leftAtMs)
        restart()
        fix(0.0, lat = 48.05)
        fix(15.0, lat = 48.06)
        assertEquals("a red light on the way changes nothing", left, departure.leftAtMs)
        assertEquals(1.5, departure.usedSince(6.5), 1e-9)
    }

    @Test
    fun `leaves after the app was killed during the charge`() {
        fix(0.0)
        restart()
        now += 20 * 60_000L
        fix(10.0)
        val left = now
        repeat(2) { fix(10.0) }
        assertEquals(left, departure.leftAtMs)
    }

    @Test
    fun `found driving far away the charge counts until the car was last seen there`() {
        fix(0.0)
        fix(0.0, 10 * 60_000L)
        val seen = now
        fix(20.0, 25 * 60_000L, lat = 48.1)
        repeat(2) { fix(20.0, lat = 48.1) }
        assertEquals(seen, departure.leftAtMs)
    }

    @Test
    fun `killed while leaving then found on the road the charge stops when last seen there`() {
        fix(0.0)
        fix(0.0, 14 * 60_000L)
        val seen = now
        fix(10.0)
        fix(10.0)
        restart()
        fix(20.0, 3 * 60_000L, lat = 48.03)
        repeat(2) { fix(20.0, lat = 48.03) }
        val left = departure.leftAtMs!!
        assertEquals("to the minute, never later", seen, left + (seen - left) % 60_000L)
    }

    @Test
    fun `back at the charger without the car having moved cancels it`() {
        fix(0.0)
        repeat(5) { fix(8.0) }
        fix(0.0, 40 * 60_000L)
        assertNull(departure.leftAtMs)
        assertEquals(0.0, departure.usedSince(5.0), 0.0)
    }

    @Test
    fun `another session starts without a departure`() {
        repeat(4) { fix(10.0) }
        assertNull(ChargeDeparture.decode(departure.encode(), start + 1).leftAtMs)
        assertNull(ChargeDeparture.decode("broken", start).leftAtMs)
    }

    @Test
    fun `a red light just after leaving keeps the time of the departure`() {
        fix(0.0)
        fix(10.0)
        val left = now
        repeat(3) { fix(10.0, lat = 48.001) }
        repeat(60) { fix(0.0, lat = 48.0015) }
        assertEquals(left, departure.leftAtMs)
        repeat(3) { fix(10.0, lat = 48.002) }
        assertEquals(left, departure.leftAtMs)
        fix(0.0)
        assertNull("back at the charger itself", departure.leftAtMs)
    }

    @Test
    fun `killed after two fast positions and back at a red light the car has left`() {
        fix(0.0)
        fix(10.0)
        val left = now
        fix(10.0, lat = 48.001)
        restart()
        fix(0.0, 40_000L, lat = 48.004)
        assertEquals(left, departure.leftAtMs)
    }

    @Test
    fun `killed after two fast positions the third one is enough`() {
        fix(0.0)
        fix(10.0)
        val left = now
        fix(10.0, lat = 48.001)
        restart()
        fix(10.0, lat = 48.002)
        assertEquals(left, departure.leftAtMs)
    }

    @Test
    fun `positions that tell no speed raise a doubt and never close`() {
        fix(0.0)
        assertTrue(departure.stillThere(now + 60_000L))
        assertFalse("not seen for long", departure.stillThere(now + 10 * 60_000L))
        repeat(5) { departure.onUnclear(++now, 48.05, 2.0) }
        assertNull(departure.leftAtMs)
        assertNotNull(departure.awaySinceMs)
        assertFalse(departure.stillThere(now))
        restart()
        assertNotNull(departure.awaySinceMs)
        fix(0.0)
        assertNull(departure.awaySinceMs)
    }

    @Test
    fun `a departure saved by an older version is read`() {
        val saved = ChargeDeparture.decode("$start;48.0;2.0;${start + 5000};9.0;$start", start)
        assertEquals(start + 5000, saved.leftAtMs)
        assertNull(saved.awaySinceMs)
    }
}
