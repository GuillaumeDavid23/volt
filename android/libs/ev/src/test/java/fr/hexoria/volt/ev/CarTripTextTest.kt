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
        assertNull(CarTripText.of(VoltVehicle.arrivalEstimate(50.0, 1800.0, false), null, null))
    }

    @Test
    fun textDisappearsOnceTheReadingIsStaleEvenWithoutMoving() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        // Same remaining distance and time: only the clock moves, as when the car is parked with navigation on.
        val fresh = CarTripText.of(
            VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = 60_000),
            null,
            DataOrigin.SIMULATED,
        )
        assertTrue(fresh is CarTripText.Arrival)
        val stale = CarTripText.of(
            VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = BatteryState.DEFAULT_MAX_AGE_MS + 1),
            null,
            DataOrigin.SIMULATED,
        )
        assertNull(stale)
        val staleWithStop = CarTripText.of(
            VoltVehicle.arrivalEstimate(50.0, 1800.0, true, nowMs = BatteryState.DEFAULT_MAX_AGE_MS + 1),
            85.0,
            DataOrigin.SIMULATED,
        )
        assertNull(staleWithStop)
    }

    @Test
    fun simulatedDataStaysTagged() {
        VoltVehicle.use(SimulatedVehicleDataProvider(socPercent = 62.0, clock = { 0L }))
        // Even if the caller passes no origin, the estimate's own flag keeps the SIM tag.
        val text = CarTripText.of(VoltVehicle.arrivalEstimate(50.0, 1800.0, false, nowMs = 0), null, null)!!
        assertEquals(CarTripText.OriginTag.SIMULATED, text.origin)
    }

    @Test
    fun mapsEveryArrivalKind() {
        val m = CarTripText.OriginTag.MEASURED
        assertEquals(
            CarTripText.Arrival(18.0, false, m),
            CarTripText.of(ArrivalEstimate.Ok(18.0, false), null, DataOrigin.MEASURED),
        )
        assertEquals(
            CarTripText.Arrival(8.0, true, m),
            CarTripText.of(ArrivalEstimate.Low(8.0, false), null, DataOrigin.MEASURED),
        )
        assertEquals(
            CarTripText.Shortfall(-12.0, m),
            CarTripText.of(ArrivalEstimate.Insufficient(-12.0, false), null, DataOrigin.MEASURED),
        )
        assertEquals(
            CarTripText.ChargingStop(85, m),
            CarTripText.of(ArrivalEstimate.ChargingPlanned(false), 84.6, DataOrigin.MEASURED),
        )
    }

    @Test
    fun onlyAMeasureIsUntagged() {
        assertEquals(CarTripText.OriginTag.MEASURED, CarTripText.OriginTag.of(DataOrigin.MEASURED))
        assertEquals(CarTripText.OriginTag.SIMULATED, CarTripText.OriginTag.of(DataOrigin.SIMULATED))
        // ESTIMATED today, MANUAL once the telemetry of PR #9 lands, and an unknown origin: all tagged.
        for (origin in DataOrigin.entries.filter { it != DataOrigin.MEASURED && it != DataOrigin.SIMULATED }) {
            assertEquals("$origin", CarTripText.OriginTag.NOT_MEASURED, CarTripText.OriginTag.of(origin))
        }
        assertEquals(CarTripText.OriginTag.NOT_MEASURED, CarTripText.OriginTag.of(null))
    }

    @Test
    fun unknownOrNonsenseStopDistanceKeepsTheGenericText() {
        val m = CarTripText.OriginTag.MEASURED
        assertEquals(
            CarTripText.ChargingStop(null, m),
            CarTripText.of(ArrivalEstimate.ChargingPlanned(false), null, DataOrigin.MEASURED),
        )
        assertEquals(
            CarTripText.ChargingStop(null, m),
            CarTripText.of(ArrivalEstimate.ChargingPlanned(false), Double.NaN, DataOrigin.MEASURED),
        )
    }
}
