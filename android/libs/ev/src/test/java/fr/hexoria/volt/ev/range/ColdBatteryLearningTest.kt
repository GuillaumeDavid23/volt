package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.PolarityEnergy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a cold battery does to the level is learned apart from what the car consumes. */
class ColdBatteryLearningTest {
    private val capacity = 50.0
    private var usedKwh = 0.0
    private var coveredS = 0.0
    private var sign = CurrentSign.DISCHARGE_POSITIVE
    private val learner = ConsumptionLearner({ capacity }, { WindowWeather(6.0, false) }, ::meter) {}
    private var t = 0L

    private fun meter() = PackMeter(PolarityEnergy(usedKwh, 0.0, coveredS, 0.0, 0.0), sign)

    private fun level(soc: Double, packTemp: Double) = BatteryState(
        soc,
        t,
        DataOrigin.MEASURED,
        source = TelemetrySource.OBD2,
        trust = DataTrust.VALIDATED_ON_VEHICLE,
        packTempReadingC = packTemp,
    )

    /** 22 km at the model's 150 Wh/km × [consumption]; the level falls [levelFactor] times faster than the energy. */
    private fun drive(consumption: Double, levelFactor: Double, packTemp: Double, each: (Int) -> Unit = {}) {
        var soc = 90.0
        repeat(22) { i ->
            each(i)
            val start = level(soc, packTemp)
            val kwh = 0.150 * consumption
            usedKwh += kwh
            coveredS += 60
            t += 60_000
            soc -= kwh * levelFactor / capacity * 100
            learner.onSegment(EnergySegment(start, level(soc, packTemp), 0.150, 1.0, 0, 60.0, 0.150))
        }
        t += 3_600_000
    }

    @Test
    fun theMeterTellsConsumptionFromAColdBattery() {
        drive(consumption = 1.05, levelFactor = 1.3, packTemp = 8.0)
        val sample = learner.learned.samples.single()
        assertEquals(1.05, sample.energyRatio!!, 1e-6)
        assertEquals(1.3, sample.levelPerEnergy!!, 1e-6)
        assertEquals(8.0, sample.packTempC!!, 1e-6)
    }

    @Test
    fun coldTripsHardlyChangeWhatAWarmBatteryIsExpectedToDo() {
        repeat(6) { drive(consumption = 1.0, levelFactor = 1.3, packTemp = 6.0) }
        val learned = learner.learned
        assertEquals(1.0, learned.factorFor(60.0, 6.0, false), 0.01)
        assertTrue(learned.levelFactorFor(6.0) > 1.2)
        assertTrue(learned.levelFactorFor(28.0) < 1.02)
        assertEquals(1.0, learned.levelFactorFor(null), 0.0)
    }

    @Test
    fun aMeterRestartedWithTheTripStillCounts() {
        drive(1.1, 1.2, 8.0) { i ->
            if (i == 5) {
                usedKwh = 0.0
                coveredS = 0.0
            }
        }
        assertEquals(1.1, learner.learned.samples.single().energyRatio!!, 1e-6)
    }

    @Test
    fun aMeterThatMissedDrivingOrWithoutSignSaysNothing() {
        drive(1.1, 1.2, 8.0) { i -> if (i in 5..8) coveredS -= 60 }
        assertNull(learner.learned.samples.last().energyRatio)
        sign = CurrentSign.UNKNOWN
        val before = learner.learned.samples.size
        val other = ConsumptionLearner({ capacity }, { null }, ::meter) {}
        other.onSegment(
            EnergySegment(level(90.0, 8.0), level(70.0, 8.0).copy(timestampMs = t + 1), 3.3, 22.0, 0, 1.0, 3.3),
        )
        assertEquals(1, before)
        assertTrue(other.learned.samples.all { it.energyRatio == null })
    }

    /** Windows learned before the split keep their cold: it is not applied a second time. */
    @Test
    fun olderWindowsAreNotCountedTwice() {
        val old = List(3) { CalibrationSample(1.3, 25.0, 60.0, 4.0, measured = true) }
        val split = CalibrationSample(1.3, 25.0, 60.0, 4.0, measured = true, energyRatio = 1.0, packTempC = 9.0)
        val samples = old + List(8) { split }
        val consumption = EnergyCalibration.globalFactor(EnergyCalibration.consumptionOnly(samples))
        val level = EnergyCalibration.levelFactor(samples, 9.0)
        assertTrue("$consumption × $level", consumption * level < 1.31)
    }

    /**
     * Three real trips with the battery at 8-10 °C, then one at 20 °C (e-208, December 2026: level over model, energy
     * measured over model). The single factor expected the warm trip 25 % too high.
     */
    @Test
    fun realColdTripsNoLongerSpoilTheWarmOne() {
        val cold = listOf(
            CalibrationSample(1.434, 20.0, 58.0, 8.1, false, true, 1.04, 8.5),
            CalibrationSample(1.489, 20.0, 48.0, 6.4, false, true, 1.05, 10.0),
            CalibrationSample(1.384, 20.0, 70.0, 7.2, false, true, 1.10, 8.5),
        )
        val factor = EnergyCalibration.globalFactor(EnergyCalibration.consumptionOnly(cold))
        val learned = LearnedConsumption(factor, 3, 60.0, true, samples = cold)
        val warm = learned.factorFor(60.0, 6.4, false) * learned.levelFactorFor(20.0)
        assertEquals(1.105, warm, 0.05)
        val stillCold = learned.factorFor(60.0, 6.4, false) * learned.levelFactorFor(9.0)
        assertTrue("$stillCold", stillCold > 1.25)
        assertNotNull(cold[0].levelPerEnergy)
    }
}
