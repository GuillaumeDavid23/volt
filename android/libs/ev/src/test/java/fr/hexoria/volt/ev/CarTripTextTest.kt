package fr.hexoria.volt.ev

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarTripTextTest {
    @After
    fun tearDown() = VoltVehicle.use(null)

    @Test
    fun noBatteryMeansNoText() {
        VoltVehicle.use(null)
        assertNull(CarTripText.of(VoltVehicle.arrivalEstimate(50.0, 1800.0, false), null))
    }

    @Test
    fun textDisappearsOnceTheReadingIsStaleEvenWithoutMoving() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        // Same remaining distance and time: only the clock moves, as when the car is parked with navigation on.
        val fresh = CarTripText.of(VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = 60_000), null)
        assertTrue(fresh is CarTripText.Arrival)
        val stale = CarTripText.of(
            VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = BatteryState.DEFAULT_MAX_AGE_MS + 1),
            null,
        )
        assertNull(stale)
        val staleWithStop = CarTripText.of(
            VoltVehicle.arrivalEstimate(50.0, 1800.0, true, nowMs = BatteryState.DEFAULT_MAX_AGE_MS + 1),
            85.0,
        )
        assertNull(staleWithStop)
    }

    @Test
    fun simulatedDataStaysTagged() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        val text = CarTripText.of(VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = 0), null)!!
        assertTrue(text.simulated)
    }

    @Test
    fun mapsEveryArrivalKind() {
        assertEquals(
            CarTripText.Arrival(18.0, low = false, simulated = false),
            CarTripText.of(ArrivalEstimate.Ok(18.0, false), null),
        )
        assertEquals(
            CarTripText.Arrival(8.0, low = true, simulated = false),
            CarTripText.of(ArrivalEstimate.Low(8.0, false), null),
        )
        assertEquals(
            CarTripText.Shortfall(-12.0, false),
            CarTripText.of(ArrivalEstimate.Insufficient(-12.0, false), null),
        )
        assertEquals(CarTripText.ChargingStop(85, false), CarTripText.of(ArrivalEstimate.ChargingPlanned(false), 84.6))
    }

    @Test
    fun unknownOrNonsenseStopDistanceKeepsTheGenericText() {
        assertEquals(
            CarTripText.ChargingStop(null, false),
            CarTripText.of(ArrivalEstimate.ChargingPlanned(false), null),
        )
        assertEquals(
            CarTripText.ChargingStop(null, false),
            CarTripText.of(ArrivalEstimate.ChargingPlanned(false), Double.NaN),
        )
    }
}
