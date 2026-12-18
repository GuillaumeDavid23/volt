package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Non-regression from the first real drive (17/12/2026, e-208 2020, Vgate iCar Pro): VoltNav 38 % and 123 km, the
 * Peugeot dashboard 80 km, OBD2 energy 13.52 kWh, SoH 90.56 %, 148 286 km. See docs/volt/RANGE_AUDIT.md.
 */
class RangeAuditTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val model = EnergyConsumptionEstimator(e208)

    private fun reading(energyKwh: Double? = null, sohPercent: Double? = null, outsideTempC: Double? = null) =
        BatteryState(
            38.0,
            0L,
            DataOrigin.MEASURED,
            energyKwh = energyKwh,
            sohPercent = sohPercent,
            outsideTempC = outsideTempC,
            source = TelemetrySource.OBD2,
            trust = DataTrust.APPROVED_BY_DRIVER,
        )

    @Test
    fun theAlpha3FigureIsReproducedFromLevelTimesNewCapacity() {
        // What the Alpha 3 did: 38 % × 46.3 kWh at the model's 141.5 Wh/km (160 Wh/km at 90 km/h, at 80 km/h).
        val r = RangeEstimator.estimate(reading(), e208.usableCapacityKwh, model, learned = false)!!
        assertEquals(EnergyBasis.SOC_AND_NEW_CAPACITY, r.energyBasis)
        assertEquals(17.59, r.energyKwh, 0.01)
        assertEquals(141.5, r.whKm, 0.1)
        assertEquals(124.3, r.km, 0.5) // 123 km on the phone at 37.8 %
    }

    @Test
    fun aCheckedEnergyReadingReplacesLevelTimesCapacity() {
        val r = RangeEstimator.estimate(reading(energyKwh = 13.52), e208.usableCapacityKwh, model, learned = false)!!
        assertEquals(EnergyBasis.MEASURED_ENERGY, r.energyBasis)
        assertEquals(13.52, r.energyKwh, 1e-9)
        assertEquals(95.5, r.km, 0.5)
        // Nothing learned yet: the widest band, and still no coefficient fitted on the dashboard's 80 km.
        assertEquals(r.km / 1.2, r.lowKm, 1e-9)
        assertEquals(ConsumptionBasis.MODEL_ONLY, r.consumptionBasis)
    }

    @Test
    fun theSohIsNeverAppliedOnTopOfAMeasuredEnergy() {
        val both = RangeEstimator.estimate(
            reading(energyKwh = 13.52, sohPercent = 90.56),
            e208.usableCapacityKwh,
            model,
            learned = false,
        )!!
        assertEquals(13.52, both.energyKwh, 1e-9)
        val sohOnly = RangeEstimator.estimate(reading(sohPercent = 90.56), e208.usableCapacityKwh, model, false)!!
        assertEquals(EnergyBasis.SOC_AND_HEALTH, sohOnly.energyBasis)
        assertEquals(0.38 * 46.3 * 0.9056, sohOnly.energyKwh, 1e-9)
    }

    @Test
    fun noFixedWinterFactorWithoutATemperature() {
        // Same figure with and without the reading's date or season: only a read temperature changes the model.
        val mild = RangeEstimator.estimate(reading(energyKwh = 13.52), 46.3, model, false)!!
        val cold = RangeEstimator.estimate(reading(energyKwh = 13.52, outsideTempC = 2.0), 46.3, model, false)!!
        assertEquals(ConsumptionBasis.MODEL_AT_TEMPERATURE, cold.consumptionBasis)
        assertTrue(cold.km < mild.km)
        assertTrue(cold.highKm - cold.lowKm < mild.highKm - mild.lowKm)
    }

    @Test
    fun aLearnedConsumptionNarrowsTheBandAndUsesTheObservedFigure() {
        // Factor 1.19: what 13.52 kWh for 80 km means against the model (169 Wh/km observed against 141.5).
        val learned = EnergyConsumptionEstimator(e208, 13.52 / 80 * 1000 / 141.5)
        val r = RangeEstimator.estimate(reading(energyKwh = 13.52), 46.3, learned, learned = true)!!
        assertEquals(ConsumptionBasis.LEARNED, r.consumptionBasis)
        assertEquals(80.0, r.km, 0.5)
        assertTrue(r.highKm / r.lowKm < 1.3)
    }

    @Test
    fun theMotorwayFigureAndTemperatureAreGivenWithTheRange() {
        // A8 (Alpha 4 campaign): 314 km on the dashboard, a charge planned at 198 km on the motorway to Royan.
        val r = RangeEstimator.estimate(reading(energyKwh = 13.52, outsideTempC = 2.0), 46.3, model, false)!!
        assertNotNull(r.motorwayKm)
        assertTrue("${r.motorwayKm} < ${r.km}", r.motorwayKm!! < r.km * 0.8)
        assertEquals(2.0, r.outsideTempC!!, 0.0)
    }

    @Test
    fun theLearnerCountsKwhLikeTheRangeSoTheSohIsNotCountedTwice() {
        val published = mutableListOf<LearnedConsumption>()
        val learner = ConsumptionLearner({ 46.3 }) { published += it }
        // The car really uses 169 Wh/km; its levels carry a checked energy that includes the battery's ageing.
        val fullKwh = 13.52 / 0.38
        var soc = 80.0
        var t = 0L
        repeat(60) {
            val next = soc - 0.169 / fullKwh * 100
            fun b(s: Double, at: Long) = BatteryState(
                s,
                at,
                DataOrigin.MEASURED,
                energyKwh = s / 100 * fullKwh,
                source = TelemetrySource.OBD2,
                trust = DataTrust.VALIDATED_ON_VEHICLE,
            )
            learner.onSegment(EnergySegment(b(soc, t), b(next, t + 40_000), 0.1415, 1.0, 0))
            soc = next
            t += 40_000
        }
        val factor = published.last().factor
        // Moves towards 169 / 141.5 = 1.19; with level × new capacity it would head for 1.42 (SoH counted twice).
        assertTrue("factor $factor", factor > 1.0 && factor < 1.2)
    }

    @Test
    fun planningCapacityFollowsTheBatteryReading() {
        val capacity = RangeEstimator.capacityKwh(reading(energyKwh = 13.52), 46.3)
        assertEquals(35.58, capacity, 0.01)
        assertNotNull(RangeEstimator.capacityKwh(reading(), 46.3))
        assertEquals(46.3, RangeEstimator.capacityKwh(reading(), 46.3), 1e-9)
    }
}
