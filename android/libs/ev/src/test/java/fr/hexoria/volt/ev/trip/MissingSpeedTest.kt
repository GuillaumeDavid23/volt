package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissingSpeedTest {
    private val speed = MissingSpeed()

    /** [meters] north of the start. */
    private fun fix(seconds: Int, meters: Double, accuracy: Double = 10.0) =
        speed.onFix(seconds * 1000L, 48.0 + meters / 111_195.0, 2.0, accuracy)

    @Test
    fun `a car driving is told once it is beyond the accuracies`() {
        assertNull(fix(0, 0.0))
        val found = (1..20).mapNotNull { fix(it, it * 14.0) }
        assertTrue("$found", found.size >= LevelWatch.MOVING_FIXES)
        assertTrue("$found", found.all { it in LevelWatch.MOVING_MPS..14.0 })
    }

    @Test
    fun `positions jumping within their accuracy are a car standing still`() {
        fix(0, 0.0, 80.0)
        val found = (1..12).mapNotNull { fix(it * 10, if (it % 2 == 0) 0.0 else 120.0, 80.0) }
        assertTrue(found.isNotEmpty())
        assertEquals(0.0, found.max(), 0.0)
    }

    @Test
    fun `nothing is compared with a position before a reset`() {
        fix(0, 0.0)
        speed.reset()
        assertNull(fix(10, 900.0))
    }
}
