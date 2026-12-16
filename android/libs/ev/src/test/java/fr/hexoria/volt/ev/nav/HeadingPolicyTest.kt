package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.HeadingPolicy.Companion.DISTRUST_SPEED_MPS
import fr.hexoria.volt.ev.nav.HeadingPolicy.Companion.TRUST_SPEED_MPS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeadingPolicyTest {
    private val policy = HeadingPolicy()

    private fun car(bearing: Float?, speed: Float?, accuracy: Float? = null) =
        policy.bearingFor(bearing, speed, accuracy, carGuidance = true)

    @Test
    fun outsideCarGuidanceTheBearingIsUntouched() {
        assertEquals(90f, policy.bearingFor(90f, 0f, 180f, carGuidance = false))
        assertEquals(90f, policy.bearingFor(90f, null, null, carGuidance = false))
    }

    @Test
    fun stoppedOrCrawlingCarKeepsItsHeading() {
        assertNull(car(90f, 0f))
        assertNull(car(90f, 1.3f, 5f))
        assertNull(car(90f, null, 5f))
    }

    @Test
    fun movingCarFollowsAPreciseBearing() {
        assertEquals(90f, car(90f, TRUST_SPEED_MPS))
        assertEquals(270f, car(270f, 13.9f, 4f))
    }

    @Test
    fun impreciseBearingIsDroppedEvenWhenMoving() {
        assertNull(car(90f, 8f, 60f))
        assertNull(car(90f, 8f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun noBearingStaysNoBearing() {
        assertNull(car(null, 10f))
        assertNull(policy.bearingFor(null, 10f, null, carGuidance = false))
    }

    @Test
    fun invalidBearingsAreDropped() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertNull(car(bad, 10f))
            assertNull(policy.bearingFor(bad, 10f, null, carGuidance = false))
        }
    }

    @Test
    fun outOfRangeBearingsAreWrapped() {
        assertEquals(0f, car(360f, 10f))
        assertEquals(10f, car(370f, 10f))
        assertEquals(350f, car(-10f, 10f))
        assertEquals(0f, HeadingPolicy.normalize(-1e-8f))
    }

    @Test
    fun invalidSpeedsMeanNoSpeed() {
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, -3f)) {
            assertNull(car(90f, bad))
        }
    }

    @Test
    fun invalidAccuracyIsIgnored() {
        assertEquals(90f, car(90f, 10f, Float.NaN))
        assertEquals(90f, car(90f, 10f, -1f))
    }

    @Test
    fun hysteresisAvoidsFlippingAroundFiveKmh() {
        val between = (TRUST_SPEED_MPS + DISTRUST_SPEED_MPS) / 2
        // Accelerating: not trusted until the upper threshold.
        assertNull(car(90f, between))
        assertEquals(90f, car(90f, TRUST_SPEED_MPS))
        // Slowing down: still trusted between both thresholds.
        assertEquals(95f, car(95f, between))
        assertEquals(95f, car(95f, DISTRUST_SPEED_MPS))
        assertNull(car(95f, DISTRUST_SPEED_MPS - 0.1f))
        // Speeding up again: the upper threshold applies once more.
        assertNull(car(95f, between))
    }

    @Test
    fun leavingGuidanceResetsTheHysteresis() {
        car(90f, 10f)
        policy.bearingFor(90f, 10f, null, carGuidance = false)
        assertNull(car(90f, (TRUST_SPEED_MPS + DISTRUST_SPEED_MPS) / 2))
    }

    @Test
    fun aMissingSpeedEndsTrust() {
        car(90f, 10f)
        assertNull(car(90f, null))
        assertNull(car(90f, (TRUST_SPEED_MPS + DISTRUST_SPEED_MPS) / 2))
    }
}
