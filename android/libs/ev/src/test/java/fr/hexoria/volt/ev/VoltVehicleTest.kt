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
    fun arrivalAndRangeAreConsistent() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 80.0, clock = { 0L }))
        val range = VoltVehicle.rangeKm(nowMs = 0)!!
        assertTrue("range $range", range in 200.0..320.0)
        val arrival = VoltVehicle.arrivalSocPercent(100.0, 3600.0 * 100 / 90, nowMs = 0)!!
        assertEquals(80.0 - 16.0 / 46.3 * 100, arrival, 0.5)
    }
}
