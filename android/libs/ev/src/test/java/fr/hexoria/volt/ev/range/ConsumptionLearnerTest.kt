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

class ConsumptionLearnerTest {
    private val capacity = 50.0
    private val published = mutableListOf<LearnedConsumption>()
    private val learner = ConsumptionLearner({ capacity }) { published += it }

    private fun obd(soc: Double, t: Long) =
        BatteryState(soc, t, DataOrigin.MEASURED, source = TelemetrySource.OBD2, trust = DataTrust.VALIDATED_ON_VEHICLE)

    private fun typed(soc: Double, t: Long) =
        BatteryState(soc, t, DataOrigin.MANUAL, source = TelemetrySource.MANUAL, trust = DataTrust.TYPED_BY_DRIVER)

    /** A trip of [km] split into OBD2 readings every km; the car really uses [realWhKm], the model [modelWhKm]. */
    private fun drive(startSoc: Double, km: Int, realWhKm: Double, modelWhKm: Double, t0: Long = 0L): Double {
        var soc = startSoc
        var t = t0
        repeat(km) {
            val next = soc - realWhKm / 1000 / capacity * 100
            learner.onSegment(EnergySegment(obd(soc, t), obd(next, t + 40_000), modelWhKm / 1000, 1.0, 0))
            soc = next
            t += 40_000
        }
        return soc
    }

    @Test
    fun aCarThatUsesMoreThanTheModelRaisesTheFactorCautiously() {
        drive(90.0, 100, realWhKm = 180.0, modelWhKm = 150.0)
        val l = learner.learned
        assertTrue(l.trips >= 2)
        assertTrue("factor ${l.factor}", l.factor > 1.0 && l.factor < 1.2)
        assertTrue(l.measured)
        assertTrue(l.active)
    }

    @Test
    fun shortOrFlatStretchesTeachNothing() {
        drive(90.0, 15, realWhKm = 300.0, modelWhKm = 150.0)
        assertTrue(published.isEmpty())
    }

    @Test
    fun chargingInTheWindowDropsIt() {
        val soc = drive(60.0, 10, realWhKm = 180.0, modelWhKm = 150.0)
        learner.onSegment(EnergySegment(obd(soc, 400_000), obd(soc + 20, 2_000_000), 0.0, 0.0, 0))
        drive(soc + 20, 12, realWhKm = 180.0, modelWhKm = 150.0, t0 = 2_000_000)
        assertTrue(published.isEmpty()) // neither 10 nor 12 km reach the 20 km window
    }

    @Test
    fun anAbsurdRatioIsIgnoredAndTheFactorStaysBounded() {
        // A wrong typed level: 40 points lost on 25 km.
        learner.onSegment(EnergySegment(typed(80.0, 0), typed(40.0, 1_800_000), 3.75, 25.0, 0))
        assertTrue(published.isEmpty())
        repeat(30) { drive(90.0, 30, realWhKm = 230.0, modelWhKm = 150.0, t0 = it * 10_000_000L) }
        assertTrue(learner.learned.factor <= ConsumptionLearner.MAX_FACTOR)
    }

    @Test
    fun typedLevelsTeachAnEstimateNotAMeasure() {
        learner.onSegment(EnergySegment(typed(80.0, 0), typed(66.0, 1_800_000), 6.0, 40.0, 0))
        assertEquals(1, learner.learned.trips)
        assertFalse(learner.learned.measured)
        assertFalse(learner.learned.active) // one trip and 40 km: not enough yet
        assertEquals(1.0, learner.learned.effectiveFactor, 0.0)
    }

    @Test
    fun unseenDrivingDropsTheWindow() {
        learner.onSegment(EnergySegment(typed(80.0, 0), typed(66.0, 3_600_000), 6.0, 40.0, 20 * 60_000L))
        assertTrue(published.isEmpty())
    }

    @Test
    fun socEstimatorReportsTheStretchBetweenTwoReliableLevels() {
        var now = 0L
        val estimator = SocEstimator({ km, _ -> km * 0.15 }, { capacity }, { now })
        val segments = mutableListOf<EnergySegment>()
        estimator.onSegment = { segments += it }
        estimator.anchor(typed(80.0, 0))
        for (i in 1..100) {
            now = i * 1000L
            estimator.onFix(25.0, now)
        }
        estimator.anchor(typed(75.0, now))
        val s = segments.single()
        assertEquals(2.475, s.km, 1e-9) // 99 intervals of 1 s at 25 m/s
        assertEquals(s.km * 0.15, s.predictedKwh, 1e-9)
        assertEquals(80.0, s.start.socPercent, 0.0)
        assertEquals(75.0, s.end.socPercent, 0.0)
    }
}
