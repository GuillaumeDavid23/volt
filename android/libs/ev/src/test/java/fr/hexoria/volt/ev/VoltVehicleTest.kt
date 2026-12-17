package fr.hexoria.volt.ev

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoltVehicleTest {
    @After
    fun tearDown() = VoltVehicle.use(null)

    @Test
    fun noProviderMeansNoData() {
        VoltVehicle.use(null)
        assertNull(VoltVehicle.rangeKm())
        assertNull(VoltVehicle.shortLabel())
        assertNull(VoltVehicle.arrivalSocPercent(100.0, 3600.0))
    }

    @Test
    fun labelsTagSimulationAndStaleness() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        assertEquals("SIM 62 % → ≈ 18 %", VoltVehicle.shortLabel(ArrivalEstimate.Ok(18.2, true), nowMs = 1_000))
        assertEquals("SIM 62 % ?", VoltVehicle.shortLabel(ArrivalEstimate.Ok(18.2, true), nowMs = 10 * 60_000))
        assertNull(VoltVehicle.rangeKm(nowMs = 10 * 60_000))
    }

    @Test
    fun snapshotLabelMatchesTheReadingAndItsArrival() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        val live = VoltVehicle.snapshot(remainingKm = 30.0, remainingS = 1800.0, nowMs = 1_000)
        val label = VoltVehicle.shortLabel(live)!!
        assertTrue(label, label.startsWith("SIM 62 % → ≈ "))
        // Stale: no arrival and a "?", whatever the route.
        val stale = VoltVehicle.snapshot(remainingKm = 100.0, remainingS = 4000.0, nowMs = 10 * 60_000)
        assertEquals("SIM 62 % ?", VoltVehicle.shortLabel(stale))
        VoltVehicle.use(null)
        assertNull(VoltVehicle.shortLabel(VoltVehicle.snapshot()))
    }

    @Test
    fun arrivalAndRangeAreConsistent() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 80.0, clock = { 0L }))
        val range = VoltVehicle.rangeKm(nowMs = 0)!!
        assertTrue("range $range", range in 200.0..320.0)
        val arrival = VoltVehicle.arrivalSocPercent(100.0, 3600.0 * 100 / 90, nowMs = 0)!!
        // No vehicle configured: the brandless placeholder, never a particular car.
        assertEquals(VehicleProfile.GENERIC_EV, VoltVehicle.profile)
        assertEquals(80.0 - 17.0 / VehicleProfile.GENERIC_EV.usableCapacityKwh * 100, arrival, 0.5)
    }
}
