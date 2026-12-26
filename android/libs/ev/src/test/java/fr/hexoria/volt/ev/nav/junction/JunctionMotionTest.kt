package fr.hexoria.volt.ev.nav.junction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JunctionMotionTest {
    private fun JunctionMotion.run(seconds: Float) = repeat((seconds * 40).toInt()) { step(0.025f) }

    @Test
    fun theCarGoesOnBetweenTwoPositions() {
        val m = JunctionMotion()
        m.onPosition(200f, 30f)
        assertEquals(200f, m.distance)
        m.run(1f)
        assertEquals(170f, m.distance, 1f)
        assertEquals(1f, m.opening)
        // The next position is a little late: caught up without a jump.
        m.onPosition(180f, 30f)
        m.step(0.025f)
        assertTrue(m.distance < 172f)
        m.run(2f)
        assertEquals(120f, m.distance, 2f)
    }

    @Test
    fun itClosesWhileTheCarGoesOn() {
        val m = JunctionMotion()
        m.onPosition(10f, 25f)
        m.run(1f)
        m.close()
        assertFalse(m.closed)
        m.run(1f)
        assertTrue(m.closed)
        assertTrue(m.distance < -30f)
    }

    @Test
    fun aStoppedCarNeedsNoNewImage() {
        val m = JunctionMotion()
        m.onPosition(100f, 0f)
        assertFalse(m.still)
        m.run(2f)
        assertTrue(m.still)
        assertEquals(100f, m.distance, 0.1f)
        m.onPosition(90f, 5f)
        assertFalse(m.still)
    }

    @Test
    fun withoutAnimationsEverythingIsImmediate() {
        val m = JunctionMotion(animated = false)
        m.onPosition(100f, 30f)
        assertEquals(1f, m.opening)
        assertTrue(m.still)
        m.onPosition(70f, 30f)
        assertEquals(70f, m.distance)
        m.close()
        assertTrue(m.closed)
    }

    @Test
    fun aSlowDeviceDrawsLess() {
        val pace = JunctionPace(JunctionQuality.HIGH)
        repeat(200) { assertFalse(pace.onFrame(0.0167f)) }
        // A few late images do not count: a phone has other things to do.
        repeat(200) { assertFalse(pace.onFrame(if (it % 10 == 0) 0.08f else 0.0167f)) }
        assertEquals(1, (0 until 90).count { pace.onFrame(0.05f) })
        assertEquals(JunctionQuality.MEDIUM, pace.quality)
        repeat(200) { assertFalse(pace.onFrame(0.034f)) }
        repeat(400) { pace.onFrame(0.2f) }
        assertEquals(JunctionQuality.LOW, pace.quality)
    }

    @Test
    fun farThingsUseSmallerCopies() {
        val image = JunctionImage(64, 64, IntArray(64 * 64) { if (it % 2 == 0) -1 else 0 })
        assertEquals(64, image.near(50f).height)
        assertEquals(16, image.near(9f).height)
        // Half transparent, but still white: the empty pixels have no color to give.
        image.half?.shared {
            assertEquals(0x7FFFFFFF, it[0])
            it
        }
    }
}
