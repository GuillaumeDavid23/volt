package fr.hexoria.volt.ev.range

import fr.hexoria.volt.ev.BatteryCapacity
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardFiguresTest {
    private val e208 = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020)

    @Test
    fun `nothing given changes nothing`() {
        assertEquals(1.0, DashboardFigures.prior(e208, null), 0.0)
        assertEquals("a typing error", 1.0, DashboardFigures.prior(e208, 15.0), 0.0)
        assertEquals(1.0, LearnedConsumption().factorFor(90.0, 10.0, false), 0.0)
    }

    @Test
    fun `a thirsty car starts higher and only part of the way`() {
        val a = DashboardFigures.prior(e208, 170.0)
        val b = DashboardFigures.prior(e208, 210.0)
        assertTrue("$a $b", a < b && b in 1.05..DashboardFigures.MAX_PRIOR)
    }

    @Test
    fun `driving replaces the dashboard`() {
        fun window(km: Double) = CalibrationSample(ratio = 1.0, km = km, speedKmh = 70.0, tempC = 12.0)
        fun after(n: Int) = LearnedConsumption(1.0, n, n * 50.0, samples = List(n) { window(50.0) }, prior = 1.2)
            .factorFor(70.0, 12.0, false)
        assertEquals(1.2, LearnedConsumption(prior = 1.2).factorFor(70.0, 12.0, false), 1e-9)
        assertEquals(1.1, after(2), 1e-6)
        assertTrue(after(18) < 1.03)
    }

    @Test
    fun `the range shown gives the mean with the real capacity`() {
        assertEquals(150.0, DashboardFigures.meanFromRange(150.0, 50.0, 45.0)!!, 1e-9)
        assertNull(DashboardFigures.meanFromRange(0.0, 50.0, 45.0))
        assertNull(DashboardFigures.meanFromRange(20.0, 90.0, 45.0))
    }

    @Test
    fun `health is counted once`() {
        val car = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020).corrected(healthPercent = 90.0)
        val nominal = car.toEnergyProfile()!!.usableCapacityKwh
        val manual = ManualVehicleDataProvider().apply { healthPercent = car.battery!!.applicableHealthPercent }
        manual.enter(60.0)
        val capacity = BatteryCapacity.of(nominal, manual.lastBattery)
        assertEquals(nominal * 0.9, capacity.effectiveKwh, 1e-9)
        assertEquals("typed_soh", capacity.provenance)
        assertNull(
            "the real capacity already has it",
            car.corrected(usableKwh = 41.0).battery!!.applicableHealthPercent,
        )
        val odd = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020).corrected(healthPercent = 9.0)
        assertNull("not a percentage", odd.battery!!.healthPercent)
    }

    @Test
    fun `agreeing with an estimate teaches nothing`() {
        var now = 1_000_000L
        val e = SocEstimator({ km, _ -> 0.15 * km }, { 46.0 }, { now })
        val manual = ManualVehicleDataProvider { now }
        manual.addListener { _, b -> b?.let(e::anchor) }
        var segments = 0
        e.onSegment = { segments++ }
        fun drive() = repeat(300) {
            now += 1000
            e.onFix(25.0, now)
        }
        manual.enter(60.0)
        drive()
        e.agree { manual.enter(57.0) }
        drive()
        manual.enter(54.0)
        assertEquals(0, segments)
        drive()
        manual.enter(51.0)
        assertEquals("two levels read on the dashboard", 1, segments)
        e.doubt()
        now += 1000
        assertTrue(!e.lastBattery!!.usableAt(now))
    }
}
