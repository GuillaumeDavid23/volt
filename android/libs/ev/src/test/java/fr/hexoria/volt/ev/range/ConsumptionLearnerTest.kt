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
    fun aChargeReadStepByStepTeachesNothing() {
        // 100 to 70 % driven, charged to 80 % half a point at a time: 20 points for 100 km are not frugal driving.
        val km = 6
        val soc = drive(100.0, km, realWhKm = 1000.0, modelWhKm = 1000.0)
        var level = soc
        var t = km * 40_000L
        repeat(10) {
            learner.onSegment(EnergySegment(obd(level, t), obd(level + 0.5, t + 60_000), 0.0, 0.0, 0))
            level += 0.5
            t += 60_000
        }
        drive(level, 16, realWhKm = 150.0, modelWhKm = 150.0, t0 = t)
        assertTrue("$published", published.isEmpty())
    }

    @Test
    fun aLevelTypedAfterAChargeTeachesNothing() {
        var now = 1_000L
        val estimate = SocEstimator({ it.lengthKm * 0.18 }, { capacity }, { now })
        estimate.onSegment = learner::onSegment
        fun drive60Km() = repeat(2_400) {
            now += 1_000
            estimate.onFix(25.0, now)
        }
        estimate.anchor(typed(100.0, now))
        drive60Km()
        estimate.charged()
        now += 60_000
        estimate.anchor(typed(86.0, now))
        assertTrue("86 % for 60 km was the charge: $published", published.isEmpty())
        drive60Km()
        now += 1_000
        estimate.anchor(typed(64.0, now))
        assertEquals("the next stretch counts again", 1, learner.learned.trips)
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
        val estimator = SocEstimator({ it.lengthKm * 0.15 }, { capacity }, { now })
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

    /**
     * 4.5.3 robustness: one bad window (a wrong typed level within the plausible range, +45 %) among consistent trips
     * moves the factor by little, and leaves no lasting trace once more trips agree.
     */
    @Test
    fun oneBadWindowNeverDurablyDegradesTheEstimates() {
        repeat(6) { drive(90.0, 30, realWhKm = 150.0, modelWhKm = 150.0, t0 = it * 10_000_000L) }
        val before = learner.learned.factor
        learner.onSegment(EnergySegment(typed(80.0, 70_000_000), typed(68.0, 71_800_000), 4.0, 25.0, 0))
        val right = learner.learned.factor
        assertTrue("before $before after $right", kotlin.math.abs(right - before) < 0.03)
        repeat(4) { drive(90.0, 30, realWhKm = 150.0, modelWhKm = 150.0, t0 = 80_000_000L + it * 10_000_000L) }
        assertEquals(1.0, learner.learned.factor, 0.02)
    }

    @Test
    fun aBadFirstWindowIsForgottenAsTrueTripsArrive() {
        learner.onSegment(EnergySegment(typed(80.0, 0), typed(68.0, 1_800_000), 4.0, 25.0, 0))
        repeat(6) { drive(90.0, 30, realWhKm = 150.0, modelWhKm = 150.0, t0 = 10_000_000L + it * 10_000_000L) }
        assertEquals(1.0, learner.learned.factor, 0.03)
    }

    @Test
    fun confidenceGrowsWithAgreeingDrivingAndTheResetForgetsEverything() {
        assertEquals(LearningConfidence.NONE, learner.learned.confidence)
        drive(90.0, 60, realWhKm = 165.0, modelWhKm = 150.0)
        assertEquals(LearningConfidence.LOW, learner.learned.confidence)
        repeat(14) { drive(90.0, 30, realWhKm = 165.0, modelWhKm = 150.0, t0 = (it + 1) * 10_000_000L) }
        assertEquals(LearningConfidence.HIGH, learner.learned.confidence)
        val cleared = learner.learned.cleared()
        assertEquals(LearningConfidence.NONE, cleared.confidence)
        assertEquals(1.0, cleared.effectiveFactor, 0.0)
        assertTrue(cleared.samples.isEmpty())
        assertEquals(learner.learned.engineVersion, cleared.engineVersion)
    }

    @Test
    fun scatteredWindowsNeverReachAHighConfidence() {
        repeat(16) {
            val real = if (it % 2 == 0) 130.0 else 180.0
            drive(90.0, 45, realWhKm = real, modelWhKm = 150.0, t0 = it * 10_000_000L)
        }
        assertTrue("${learner.learned.km}", learner.learned.km > 300)
        assertEquals(LearningConfidence.MEDIUM, learner.learned.confidence)
    }
}
