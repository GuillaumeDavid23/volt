package fr.hexoria.volt.ev.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeadingPolicyTest {
    @Test
    fun outsideCarGuidanceTheBearingIsUntouched() {
        assertEquals(90f, HeadingPolicy.bearingFor(90f, 0f, 180f, carGuidance = false))
        assertEquals(90f, HeadingPolicy.bearingFor(90f, null, null, carGuidance = false))
    }

    @Test
    fun stoppedOrCrawlingCarKeepsItsHeading() {
        assertNull(HeadingPolicy.bearingFor(90f, 0f, null, carGuidance = true))
        assertNull(HeadingPolicy.bearingFor(90f, 1.3f, 5f, carGuidance = true))
        assertNull(HeadingPolicy.bearingFor(90f, null, 5f, carGuidance = true))
    }

    @Test
    fun movingCarFollowsAPreciseBearing() {
        assertEquals(90f, HeadingPolicy.bearingFor(90f, HeadingPolicy.MIN_SPEED_MPS, null, carGuidance = true))
        assertEquals(270f, HeadingPolicy.bearingFor(270f, 13.9f, 4f, carGuidance = true))
    }

    @Test
    fun imprecisBearingIsDroppedEvenWhenMoving() {
        assertNull(HeadingPolicy.bearingFor(90f, 8f, 60f, carGuidance = true))
    }

    @Test
    fun noBearingStaysNone() {
        assertNull(HeadingPolicy.bearingFor(null, 20f, null, carGuidance = true))
    }
}
