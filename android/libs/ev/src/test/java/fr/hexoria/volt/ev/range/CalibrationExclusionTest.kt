package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which stretches may teach the per-vehicle calibration (docs/volt/ENERGY_MODEL.md §6). SYNTHETIC stretches. */
class CalibrationExclusionTest {
    private val published = mutableListOf<LearnedConsumption>()
    private val learner = ConsumptionLearner({ 50.0 }) { published += it }

    private fun obd(soc: Double, t: Long) =
        BatteryState(soc, t, DataOrigin.MEASURED, source = TelemetrySource.OBD2, trust = DataTrust.VALIDATED_ON_VEHICLE)

    /** 30 km in 30 min, 10 points (5 kWh), split in 3 stretches with [unseenEach] without GPS each. */
    private fun window(predictedKwh: Double, unseenEach: Long, t0: Long = 0L) {
        for (i in 0 until 3) {
            val a = obd(80.0 - i * 10.0 / 3, t0 + i * 600_000L)
            val b = obd(80.0 - (i + 1) * 10.0 / 3, t0 + (i + 1) * 600_000L)
            learner.onSegment(EnergySegment(a, b, predictedKwh / 3, 10.0, unseenEach, 600.0))
        }
    }

    @Test
    fun aFullyTrackedWindowTeaches() {
        window(5.0, 0L)
        assertEquals(1, published.size)
        assertEquals(1.0, published.single().samples.single().ratio, 1e-9)
    }

    @Test
    fun manyShortGpsGapsAddUpAndDropTheWindow() {
        // 4 min unseen per stretch: each under the 5 min limit, 12 min of 30 in total (40 %).
        window(5.0, 4 * 60_000L)
        assertTrue(published.isEmpty())
        // 1 min per stretch (10 %): kept.
        window(5.0, 60_000L, t0 = 10_000_000L)
        assertEquals(1, published.size)
    }

    /** One odd window (towing, snow, a wrong level) moves the factor by a bounded step and is not applied yet. */
    @Test
    fun aSingleTripNeverOvercorrects() {
        window(5.0 / 1.55, 0L) // the car used 55 % more than the model
        val l = learner.learned
        assertTrue("factor ${l.factor}", l.factor <= 1.0 + ConsumptionLearner.MAX_STEP + 1e-9)
        assertFalse(l.active)
        assertEquals(1.0, l.effectiveFactor, 0.0)
        assertEquals(1.0, l.factorFor(80.0, 3.0, false), 0.0)
    }

    /**
     * Windows live in memory: after a process kill the estimator and the learner start empty, the first reliable level
     * only opens a window, and an estimate carried over from before is never the end of one.
     */
    @Test
    fun aProcessKillNeverJoinsTwoLevelsAcrossIt() {
        var now = 1_000_000L
        val before = SocEstimator({ km, _ -> 0.15 * km }, { 50.0 }, { now })
        before.anchor(obd(80.0, now))
        val carried = before.lastBattery!!
        // Restart: new objects, the estimate resumed, then a new OBD2 level.
        val after = SocEstimator({ km, _ -> 0.15 * km }, { 50.0 }, { now })
        val segments = mutableListOf<EnergySegment>()
        after.onSegment = { segments += it }
        now += 60_000
        after.resume(carried)
        after.anchor(obd(60.0, now))
        assertTrue(segments.isEmpty())
    }

    /** The learner compares the energy used with the model for the distance GPS saw, never with a trip prediction. */
    @Test
    fun anInterruptedTripIsComparedOnTheDrivenPortionOnly() {
        // Navigation planned 120 km, cancelled after 30: the segments only carry the 30 km driven.
        window(5.0, 0L)
        val sample = published.single().samples.single()
        assertEquals(30.0, sample.km, 1e-9)
        assertEquals(1.0, sample.ratio, 1e-9)
    }
}
