package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.range.ConsumptionLearner
import fr.hexoria.volt.ev.range.EnergyBasis
import fr.hexoria.volt.ev.range.EnergySegment
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.RangeEstimator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * One capacity for every consumer (docs/volt/ENERGY_MODEL.md §9). The e-208 figures are the reference vehicle's real
 * readings of 17/12/2026 (D865 13.52 kWh at 37.57 %, D860 90.56 %); nothing here is tuned on them.
 */
class BatteryCapacityTest {
    private val nominal = 46.3

    private fun obd(soc: Double, energy: Double? = null, soh: Double? = null, t: Long = 0L) = BatteryState(
        soc,
        t,
        DataOrigin.MEASURED,
        energyKwh = energy,
        sohPercent = soh,
        source = TelemetrySource.OBD2,
        trust = DataTrust.VALIDATED_ON_VEHICLE,
    )

    private class Fixed(val reading: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, reading)

        override fun stop() = Unit
    }

    @After
    fun tearDown() {
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    @Test
    fun nothingValidatedIsTheCatalogue() {
        val c = BatteryCapacity.of(nominal, obd(50.0))
        assertEquals(EnergyBasis.SOC_AND_NEW_CAPACITY, c.basis)
        assertEquals(nominal, c.effectiveKwh, 0.0)
        assertNull(c.appliedSohPercent)
        assertEquals("catalogue", c.provenance)
        assertEquals(BatteryCapacity.catalogue(nominal), BatteryCapacity.of(nominal, null))
    }

    @Test
    fun aCheckedEnergyIsUsedAsIsAndTheSohIsNotAppliedOnTop() {
        val reading = obd(37.57, energy = 13.52, soh = 90.56)
        val c = BatteryCapacity.of(nominal, reading)
        assertEquals(EnergyBasis.MEASURED_ENERGY, c.basis)
        assertEquals(13.52 / 37.57 * 100, c.effectiveKwh, 1e-9) // 35.99 kWh, not 46.3 × 0.9056 × anything
        assertNull(c.appliedSohPercent)
        assertEquals(13.52, c.availableKwh(reading), 1e-9)
        assertEquals("measured", c.provenance)
    }

    @Test
    fun aValidatedSohAloneScalesTheNominalOnce() {
        val reading = obd(50.0, soh = 90.56)
        val c = BatteryCapacity.of(nominal, reading)
        assertEquals(EnergyBasis.SOC_AND_HEALTH, c.basis)
        assertEquals(nominal * 0.9056, c.effectiveKwh, 1e-9)
        assertEquals(90.56, c.appliedSohPercent!!, 0.0)
        assertEquals(0.5 * nominal * 0.9056, c.availableKwh(reading), 1e-9)
    }

    @Test
    fun neverAboveTheCatalogue() {
        // A check passes up to 105 % of the nominal: the plan still counts a new battery at most.
        val reading = obd(50.0, energy = 24.0)
        val c = BatteryCapacity.of(nominal, reading)
        assertEquals(nominal, c.effectiveKwh, 0.0)
        assertEquals(nominal / 2, c.availableKwh(reading), 1e-9)
        assertEquals(nominal, BatteryCapacity.of(nominal, obd(50.0, soh = 104.0)).effectiveKwh, 0.0)
    }

    @Test
    fun nearEmptyTheRatioSaysNothing() {
        val reading = obd(0.5, energy = 0.3, soh = 90.0)
        val c = BatteryCapacity.of(nominal, reading)
        assertEquals(nominal * 0.9, c.effectiveKwh, 1e-9)
        assertEquals(0.3, c.availableKwh(reading), 0.0)
    }

    /** Fails if any consumer reduces the energy twice (capacity already aged, then SoH again). */
    @Test
    fun noConsumerAppliesTheSohTwice() {
        val reading = obd(60.0, soh = 80.0)
        val effective = nominal * 0.8
        VoltVehicle.use(Fixed(reading), VehicleProfile.PEUGEOT_E208_2020)
        // Planner, charge times, alerts: the planning profile carries the effective capacity, never × SoH again.
        assertEquals(effective, VoltVehicle.planningProfile(0L).usableCapacityKwh, 1e-9)
        assertEquals(effective, VoltVehicle.capacity(0L).effectiveKwh, 1e-9)
        // Range: level × effective.
        val range = RangeEstimator.estimate(reading, nominal, VoltVehicle.estimator, false)!!
        assertEquals(0.6 * effective, range.energyKwh, 1e-9)
        // Arrival: kWh ÷ effective, the same points as the planner.
        val kwh = VoltVehicle.estimator.segmentKwh(RouteSegment(30.0, 60.0))
        val arrival = VoltVehicle.arrivalSocPercent(30.0, 1800.0, 0L)!!
        assertEquals(60.0 - kwh / effective * 100, arrival, 1e-9)
        // Estimate carried forward: same kWh per point as its anchor.
        var now = 0L
        val estimate = SocEstimator({ km, _ -> 0.15 * km }, { nominal }, { now })
        estimate.anchor(reading)
        estimate.onFix(25.0, 0L)
        repeat(400) {
            now += 1000
            estimate.onFix(25.0, now)
        }
        val carried = estimate.lastBattery!!
        assertEquals(60.0 - 1.5 / effective * 100, carried.socPercent, 0.01)
        assertSame(BatteryCapacity.of(nominal, reading).basis, BatteryCapacity.of(nominal, carried).basis)
        assertEquals(effective, BatteryCapacity.of(nominal, carried).effectiveKwh, 1e-9)
        // Learning: 10 points of an 80 % battery are 3.704 kWh, not 4.63 nor 2.96.
        val published = mutableListOf<LearnedConsumption>()
        val learner = ConsumptionLearner({ nominal }) { published += it }
        learner.onSegment(EnergySegment(obd(60.0, soh = 80.0), obd(50.0, soh = 80.0, t = 1_800_000), 3.704, 25.0, 0))
        assertEquals(1.0, published.single().samples.single().ratio, 1e-3)
    }
}
