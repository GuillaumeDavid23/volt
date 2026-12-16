package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class CarTripTextFromVehicleTest {
    private val measured = BatteryState(80.0, 0L, DataOrigin.MEASURED)
    private val simulated = BatteryState(40.0, 0L, DataOrigin.SIMULATED)
    private val ok = ArrivalEstimate.of(60.0, 80.0, simulated = false)!!

    /** Returns [readings] one after the other, the last one forever. */
    private fun sequence(vararg readings: BatteryState?): () -> BatteryState? {
        var next = 0
        return { readings[minOf(next++, readings.lastIndex)] }
    }

    @Test
    fun estimateAndTagComeFromTheSameReading() {
        val text = CarTripText.fromReadings(sequence(simulated), { ok }, { null }) as CarTripText.Arrival
        assertEquals(CarTripText.OriginTag.SIMULATED, text.origin)
    }

    @Test
    fun readingReplacedDuringTheComputationShowsNothing() {
        // Measured first, then the source switches to the simulator while the estimate is computed.
        assertNull(CarTripText.fromReadings(sequence(measured, simulated), { ok }, { null }))
    }

    @Test
    fun noFreshReadingShowsNothing() {
        assertNull(CarTripText.fromReadings(sequence(null), { ok }, { null }))
    }

    @Test
    fun distanceIsOnlyAskedForAPlannedStop() {
        val planned = ArrivalEstimate.ChargingPlanned(false)
        assertEquals(
            CarTripText.ChargingStop(42L, CarTripText.OriginTag.MEASURED),
            CarTripText.fromReadings(sequence(measured), { planned }, { 42.2 }),
        )
        var asked = false
        CarTripText.fromReadings(sequence(measured), { ok }, {
            asked = true
            1.0
        })
        assertFalse(asked)
    }
}
