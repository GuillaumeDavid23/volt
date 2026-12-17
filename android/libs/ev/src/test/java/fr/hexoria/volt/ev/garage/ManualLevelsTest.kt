package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A7 (Alpha 4 campaign): 96 % typed on the e-208, a switch to the Megane and back, and the app asked again. */
class ManualLevelsTest {
    private val t0 = 1_000_000_000L
    private val minute = 60_000L

    private fun typed(soc: Double, at: Long = t0, until: Long? = null) =
        BatteryState(soc, at, DataOrigin.MANUAL, validUntilMs = until)

    @Test
    fun aLevelComesBackWithItsVehicleOnly() {
        val levels = ManualLevels.EMPTY.leave("e208", typed(96.0))
        val back = levels.levelOf("e208", t0 + 10 * minute)!!
        assertEquals(96.0, back.socPercent, 0.0)
        // Its age is kept: the switch never makes it fresher.
        assertEquals(t0, back.timestampMs)
        assertNull(levels.levelOf("megane", t0 + 10 * minute))
    }

    @Test
    fun switchingThereAndBackRestoresTheTypedLevel() {
        // e-208 at 96 % → Megane (nothing typed for it) → back to the e-208 10 min later.
        val (toMegane, megane) = ManualLevels.EMPTY.switchVehicle("e208", typed(96.0), "megane", t0 + minute)
        assertNull(megane)
        val (_, e208) = toMegane.switchVehicle("megane", null, "e208", t0 + 10 * minute)
        assertEquals(96.0, e208!!.socPercent, 0.0)
        assertEquals(t0, e208.timestampMs)
        // A first switch (no previous vehicle known) keeps nothing and restores nothing.
        assertNull(ManualLevels.EMPTY.switchVehicle(null, typed(50.0), "e208", t0).second)
    }

    @Test
    fun aStaleLevelIsNotRestored() {
        val levels = ManualLevels.EMPTY.leave("e208", typed(96.0))
        assertNull(levels.levelOf("e208", t0 + BatteryState.MANUAL_MAX_AGE_MS))
        val longer = ManualLevels.EMPTY.leave("e208", typed(80.0, until = t0 + 120 * minute))
        assertEquals(80.0, longer.levelOf("e208", t0 + 90 * minute)!!.socPercent, 0.0)
        assertNull(longer.levelOf("e208", t0 + 120 * minute))
    }

    @Test
    fun leavingWithoutATypedLevelForgetsTheOldOne() {
        val levels = ManualLevels.EMPTY.leave("e208", typed(96.0)).leave("e208", null)
        assertNull(levels.levelOf("e208", t0 + minute))
    }

    @Test
    fun theTextRoundTripsAndDropsStaleEntries() {
        val levels = ManualLevels.EMPTY
            .leave("e208", typed(96.0, until = t0 + 60 * minute))
            .leave("megane", typed(42.5, at = t0 - 40 * minute))
        val text = levels.encode(t0 + minute)
        val read = ManualLevels.decode(text)
        assertEquals(96.0, read.levelOf("e208", t0 + minute)!!.socPercent, 0.0)
        assertEquals(t0 + 60 * minute, read.levelOf("e208", t0 + minute)!!.validUntilMs)
        assertNull(read.levelOf("megane", t0 + minute))
        assertEquals(1, text.lines().size)
    }

    @Test
    fun brokenTextGivesNothing() {
        assertNull(ManualLevels.decode("garbage\ne208;x;1;").levelOf("e208", t0))
        assertNull(ManualLevels.decode(null).levelOf("e208", t0))
    }
}
