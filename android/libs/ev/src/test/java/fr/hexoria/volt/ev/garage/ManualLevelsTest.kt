package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun aTypedLevelExpiredByDrivingLeavesAsItsEstimate() {
        val now = t0 + 14 * 60_000
        // The typed 96 % expired after a few minutes of driving; the estimate carried from it is still good.
        val expired = typed(96.0, until = t0 + 5 * 60_000)
        val estimate = fr.hexoria.volt.ev.BatteryState(
            91.0,
            now,
            fr.hexoria.volt.ev.DataOrigin.ESTIMATED,
            source = fr.hexoria.volt.ev.TelemetrySource.ESTIMATE,
            trust = fr.hexoria.volt.ev.DataTrust.ESTIMATED,
            uncertaintyPoints = 3.2,
        )
        val leaving = ManualLevels.leaving(expired, estimate, now)
        assertEquals(estimate, leaving)
        val (levels, _) = ManualLevels.EMPTY.switchVehicle("e208", leaving, "megane", now)
        // Back to the e-208 two minutes later, through the stored text.
        val (_, back) = ManualLevels.decode(levels.encode(now + 120_000))
            .switchVehicle("megane", null, "e208", now + 120_000)
        assertEquals(91.0, back!!.socPercent, 0.0)
        assertTrue(back.estimated)
        assertEquals(3.2, back.uncertaintyPoints!!, 1e-9)
        // A typed level still valid leaves as typed, and comes back as typed.
        val fresh = typed(50.0, at = now).copy(source = fr.hexoria.volt.ev.TelemetrySource.MANUAL)
        assertEquals(fresh, ManualLevels.leaving(fresh, estimate, now))
        val text = ManualLevels.EMPTY.leave("x", fresh).encode(now)
        assertEquals(false, ManualLevels.decode(text).levelOf("x", now)!!.estimated)
    }

    /** S8, campaign 3: after a kill in guidance, the estimate of 1 min ago carries on instead of asking again. */
    @Test
    fun theEstimateCarriesOnAfterARestart() {
        val now = t0 + 40 * 60_000
        val estimate = BatteryState(
            75.0,
            now - 60_000,
            DataOrigin.ESTIMATED,
            source = fr.hexoria.volt.ev.TelemetrySource.ESTIMATE,
            trust = fr.hexoria.volt.ev.DataTrust.ESTIMATED,
            uncertaintyPoints = 4.0,
        )
        val stored = ManualLevels.decode(ManualLevels.EMPTY.leave("e208", estimate).encode(now))
        // The typed 80 % expired while driving: the estimate comes back, still an estimate, with its uncertainty.
        val expired = typed(80.0, until = t0 + 10 * 60_000)
        val back = stored.estimateAfterRestart("e208", expired, now)!!
        assertEquals(DataOrigin.ESTIMATED, back.origin)
        assertEquals(75.0, back.socPercent, 0.0)
        assertEquals(now - 60_000, back.timestampMs)
        assertEquals(4.0, back.uncertaintyPoints!!, 1e-9)
        // A level typed since starts afresh; another vehicle gets nothing.
        val usable = typed(60.0, at = now - 30_000).copy(source = fr.hexoria.volt.ev.TelemetrySource.MANUAL)
        assertNull(stored.estimateAfterRestart("e208", usable, now))
        // Still usable itself, the level the estimate comes from does not make it forget the way driven since.
        val carried = ManualLevels.EMPTY.leave("e208", estimate.copy(sourceAtMs = usable.timestampMs))
        assertEquals(75.0, carried.estimateAfterRestart("e208", usable, now)!!.socPercent, 0.0)
        assertNull(stored.estimateAfterRestart("megane", null, now))
        // After a long break it comes back too, with its time: the driver is asked about it. Not the next day.
        val late = stored.estimateAfterRestart("e208", null, now + BatteryState.MANUAL_MAX_AGE_MS)!!
        assertEquals(now - 60_000, late.timestampMs)
        assertNull(stored.estimateAfterRestart("e208", null, now + BatteryState.ESTIMATE_MAX_AGE_MS))
        // A typed level kept for a vehicle is never turned into an estimate.
        val typedOnly = ManualLevels.EMPTY.leave("e208", typed(70.0, at = now - 60_000))
        assertNull(typedOnly.estimateAfterRestart("e208", null, now))
    }
}
