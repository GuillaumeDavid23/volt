package fr.hexoria.volt.ev.nearest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearestFixTest {
    private fun fix(ageMs: Long, accuracyM: Double? = 10.0, speed: Double? = 90.0) =
        NearestFix(45.7, 4.8, accuracyM, ageMs, 90.0, speed)

    @Test
    fun `an old or vague fix is not used`() {
        assertTrue(fix(1_000).usable)
        assertTrue(fix(120_000, speed = null).usable)
        assertFalse(fix(120_001, speed = null).usable)
        assertFalse(fix(-1).usable)
        assertFalse(fix(1_000, accuracyM = 1_500.0).usable)
        assertTrue(fix(1_000, accuracyM = null).usable)
    }

    @Test
    fun `the way driven since the fix counts as vagueness`() {
        // 90 km/h is 25 m/s: 30 s is 750 m, plus 10 m of accuracy.
        assertEquals(750.0, fix(30_000).driftM, 1e-9)
        assertTrue(fix(30_000).usable)
        // 40 s is 1 km: the car is no longer near the fix.
        assertFalse(fix(40_000).usable)
        assertFalse(fix(119_000).usable)
        // Standing, the same age is fine.
        assertTrue(fix(119_000, speed = 0.0).usable)
        assertFalse(fix(20_000, accuracyM = 600.0).usable)
    }

    @Test
    fun `the heading counts only on a recent fix with a speed`() {
        assertEquals(Heading(90.0, 90.0), fix(5_000).heading)
        assertNull(fix(11_000).heading)
        assertNull(fix(1_000, speed = null).heading)
    }

    @Test
    fun `a fix older than half a minute says its age`() {
        assertNull(fix(30_000).staleMinutes)
        assertEquals(1, fix(31_000).staleMinutes)
        assertEquals(2, fix(100_000).staleMinutes)
    }
}
