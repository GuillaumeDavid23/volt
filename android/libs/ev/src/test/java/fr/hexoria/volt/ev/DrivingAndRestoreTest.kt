package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingAndRestoreTest {
    @Test
    fun drivingNeedsSeveralFastFixesAndSurvivesTrafficLights() {
        val d = DrivingDetector()
        var t = 0L
        assertFalse(d.onFix(10.0, t))
        assertFalse(d.onFix(10.0, ++t * 1000))
        assertTrue(d.onFix(10.0, ++t * 1000))
        assertTrue(d.driving)
        // Red light, jam: 2 min stopped is still driving.
        assertFalse(d.onFix(0.0, t * 1000 + 120_000))
        assertTrue(d.driving)
        assertFalse(d.onFix(Double.NaN, t * 1000 + 200_000))
        // Parked after 3 min without a fast fix.
        assertTrue(d.onFix(0.0, t * 1000 + 181_000))
        assertFalse(d.driving)
        // Walking speed never counts.
        repeat(10) { d.onFix(1.5, 1_000_000L + it * 1000) }
        assertFalse(d.driving)
    }

    @Test
    fun clockGoingBackEndsDriving() {
        val d = DrivingDetector()
        repeat(3) { d.onFix(20.0, 10_000_000L + it * 1000) }
        assertTrue(d.driving)
        d.onFix(0.0, 5_000_000L)
        assertFalse(d.driving)
    }

    @Test
    fun restartNeverLengthensATypedLevel() {
        var now = 90_000_000L
        val before = ManualVehicleDataProvider { now }
        before.setDriving(10 * 60_000L)
        before.enter(70.0)
        val saved = before.lastBattery!!
        // App restarted 5 min later, mid-trip: same time and same end of validity.
        now += 5 * 60_000L
        val after = ManualVehicleDataProvider { now }
        after.restore(saved.socPercent, saved.timestampMs, saved.validUntilMs)
        val restored = after.lastBattery!!
        assertEquals(saved.validUntilMs, restored.validUntilMs)
        assertFalse(restored.isStale(now))
        assertTrue(restored.isStale(now + 5 * 60_000L + 1))
        // Restored after it expired: shown stale with its age, never fresh again.
        now += 60 * 60_000L
        val late = ManualVehicleDataProvider { now }
        late.restore(70.0, saved.timestampMs, saved.validUntilMs)
        assertTrue(late.lastBattery!!.isStale(now))
        // Saved time ahead of the clock (clock moved back): stale.
        val skewed = ManualVehicleDataProvider { now }
        skewed.restore(70.0, now + 3_600_000L)
        assertTrue(skewed.lastBattery!!.isStale(now))
        assertEquals(DataTrust.TYPED_BY_DRIVER, skewed.lastBattery!!.trust)
    }
}
