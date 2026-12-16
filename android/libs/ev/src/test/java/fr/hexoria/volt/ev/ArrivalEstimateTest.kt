package fr.hexoria.volt.ev

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalEstimateTest {
    @After
    fun tearDown() = VoltVehicle.use(null)

    @Test
    fun classifiesBySocAndKeepsTheDeficit() {
        assertEquals(ArrivalEstimate.Ok(40.0, false), ArrivalEstimate.of(40.0, 80.0, false))
        assertEquals(ArrivalEstimate.Ok(15.0, false), ArrivalEstimate.of(15.0, 80.0, false))
        assertEquals(ArrivalEstimate.Low(14.9, true), ArrivalEstimate.of(14.9, 80.0, true))
        assertEquals(ArrivalEstimate.Low(0.0, false), ArrivalEstimate.of(0.0, 80.0, false))
        val deficit = ArrivalEstimate.of(-12.4, 30.0, false)
        assertEquals(ArrivalEstimate.Insufficient(-12.4, false), deficit)
        assertEquals(12.4, (deficit as ArrivalEstimate.Insufficient).missingPercent, 1e-9)
    }

    @Test
    fun rejectsNumbersThatAreNotFinite() {
        assertNull(ArrivalEstimate.of(Double.NaN, 50.0, false))
        assertNull(ArrivalEstimate.of(Double.NEGATIVE_INFINITY, 50.0, false))
        assertNull(ArrivalEstimate.of(10.0, Double.NaN, false))
    }

    @Test
    fun neverExceedsTheCurrentCharge() {
        assertEquals(ArrivalEstimate.Ok(50.0, false), ArrivalEstimate.of(70.0, 50.0, false))
    }

    @Test
    fun longTripShowsAnInsufficientRangeInsteadOfZero() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 20.0, clock = { 0L }))
        val estimate = VoltVehicle.arrivalEstimate(300.0, 3 * 3600.0, chargingStopsAhead = false, nowMs = 0)
        assertTrue("$estimate", estimate is ArrivalEstimate.Insufficient)
        assertTrue(estimate!!.simulated)
        val label = VoltVehicle.shortLabel(estimate, nowMs = 0)!!
        assertTrue(label, label.startsWith("SIM 20 % → ⚠ ≈ −"))
    }

    @Test
    fun plannedChargingHidesTheFigure() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 20.0, clock = { 0L }))
        val estimate = VoltVehicle.arrivalEstimate(300.0, 3 * 3600.0, chargingStopsAhead = true, nowMs = 0)
        assertEquals(ArrivalEstimate.ChargingPlanned(true), estimate)
        assertEquals("SIM 20 % → ⚡", VoltVehicle.shortLabel(estimate, nowMs = 0))
    }

    @Test
    fun invalidRouteInputsGiveNoEstimate() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 60.0, clock = { 0L }))
        assertNull(VoltVehicle.arrivalEstimate(Double.NaN, 3600.0, false, nowMs = 0))
        assertNull(VoltVehicle.arrivalEstimate(100.0, Double.POSITIVE_INFINITY, false, nowMs = 0))
        assertNull(VoltVehicle.arrivalEstimate(-5.0, 3600.0, false, nowMs = 0))
        assertEquals(ArrivalEstimate.Ok(60.0, true), VoltVehicle.arrivalEstimate(0.0, 0.0, false, nowMs = 0))
    }

    @Test
    fun staleReadingGivesNothing() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 60.0, clock = { 0L }))
        assertNull(VoltVehicle.arrivalEstimate(10.0, 600.0, false, nowMs = 10 * 60_000))
    }

    @Test
    fun percentUsesARealMinusSign() {
        assertEquals("18 %", VoltVehicle.percent(18.2))
        assertEquals("−12 %", VoltVehicle.percent(-12.4))
        assertEquals("−0 %", VoltVehicle.percent(-0.3))
    }
}
