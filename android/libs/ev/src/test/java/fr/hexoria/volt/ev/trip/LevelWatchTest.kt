package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LevelWatchTest {
    private var now = 1_000_000_000L
    private var watch = LevelWatch()
    private var place = LevelWatch.Place.ORDINARY
    private var level = level(58.0, 4.0)

    private fun level(soc: Double, error: Double?, origin: DataOrigin = DataOrigin.ESTIMATED) = BatteryState(
        soc,
        now,
        origin,
        source = if (origin == DataOrigin.ESTIMATED) TelemetrySource.ESTIMATE else TelemetrySource.MANUAL,
        uncertaintyPoints = error,
    )

    private fun fix(speed: Double, afterMs: Long = 1000L, lat: Double = 48.0): LevelWatch.Ask? {
        now += afterMs
        return watch.onFix(LevelWatch.Fix(now, lat, 2.0, speed), level) { place }
    }

    /** Stands still for [minutes] with a fix every second minute, then leaves; what is asked. */
    private fun stop(minutes: Int): LevelWatch.Ask? {
        fix(0.0)
        val still = (1..minutes / 2).mapNotNull { fix(0.0, 120_000L) }
        assertTrue("asked while standing", still.isEmpty())
        return (1..3).firstNotNullOfOrNull { fix(10.0) }
    }

    @Test
    fun `asks once when leaving after a real stop`() {
        assertEquals(LevelWatch.Ask.Confirm(58.0), stop(24))
        assertNull(fix(10.0))
    }

    @Test
    fun `never at a red light nor after a short stop`() {
        repeat(5) { assertNull(stop(2)) }
        assertNull(stop(10))
    }

    @Test
    fun `a precise estimate is not questioned`() {
        level = level(58.0, 2.5)
        assertNull(stop(40))
    }

    @Test
    fun `a stop where the car can charge asks for the new level`() {
        place = LevelWatch.Place.NEAR_STATION
        assertNull(stop(10))
        assertEquals(LevelWatch.Ask.AfterCharge(58.0), stop(20))
        place = LevelWatch.Place.PLANNED_CHARGE
        assertEquals(LevelWatch.Ask.AfterCharge(58.0), stop(8))
        place = LevelWatch.Place.USUAL_CHARGE
        assertEquals("a short stop at home", LevelWatch.Ask.Confirm(58.0), stop(30))
        assertEquals(LevelWatch.Ask.AfterCharge(58.0), stop(90))
    }

    @Test
    fun `a level given during the stop is enough`() {
        fix(0.0)
        now += 30 * 60_000L
        level = level(80.0, null, DataOrigin.MANUAL)
        assertNull((1..3).firstNotNullOfOrNull { fix(10.0) })
    }

    @Test
    fun `asks when the app comes back at the same place even after a restart`() {
        fix(0.0)
        watch = LevelWatch.decode(watch.encode())
        assertEquals(LevelWatch.Ask.Confirm(58.0), fix(0.0, 9 * 3_600_000L))
        watch = LevelWatch.decode(watch.encode())
        assertNull("once per stop", fix(0.0, 3_600_000L))
    }

    @Test
    fun `a car that moved unseen is not at that level any more`() {
        fix(0.0)
        assertNull(fix(0.0, 3_600_000L, lat = 48.1))
        fix(0.0)
        now += 3_600_000L
        assertNull((1..3).firstNotNullOfOrNull { fix(10.0, lat = 48.2) })
    }

    @Test
    fun `an unreadable save starts afresh`() {
        assertNull(LevelWatch.decode("x;y").stoppedSinceMs)
        assertNull(LevelWatch.decode(null).stoppedSinceMs)
    }
}
