package fr.hexoria.volt.ev

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Android Auto texts read from one [VoltVehicle.snapshot]. */
class CarTripTextFromTelemetryTest {
    private val now = 80_000_000L

    private class Fake : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun emit(battery: BatteryState?) = publish(ConnectionState.CONNECTED, battery)
    }

    private val fake = Fake().also { VoltVehicle.use(it) }

    @After
    fun tearDown() = VoltVehicle.use(null)

    private fun reading(origin: DataOrigin, source: TelemetrySource, ts: Long = now) =
        BatteryState(80.0, ts, origin, source = source)

    private fun onRoute(stopAhead: Boolean = false) = VoltVehicle.snapshot(50.0, 1800.0, stopAhead, now)

    @Test
    fun estimateAndTagComeFromTheSnapshot() {
        fake.emit(reading(DataOrigin.SIMULATED, TelemetrySource.SIMULATOR))
        val text = CarTripText.fromTelemetry(onRoute()) { null } as CarTripText.Arrival
        assertEquals(CarTripText.OriginTag.SIMULATED, text.origin)
        fake.emit(reading(DataOrigin.MEASURED, TelemetrySource.OBD2))
        assertEquals(
            CarTripText.OriginTag.MEASURED,
            (CarTripText.fromTelemetry(onRoute()) { null } as CarTripText.Arrival).origin,
        )
    }

    @Test
    fun displayOnlyOrStaleReadingsShowNothing() {
        fake.emit(reading(DataOrigin.MEASURED, TelemetrySource.CAR_HOST))
        assertNull(CarTripText.fromTelemetry(onRoute()) { null })
        fake.emit(reading(DataOrigin.MEASURED, TelemetrySource.OBD2, now - BatteryState.DEFAULT_MAX_AGE_MS - 1))
        assertNull(CarTripText.fromTelemetry(onRoute()) { null })
        assertNull(CarTripText.fromTelemetry(VoltVehicle.snapshot(nowMs = now)) { null })
    }

    @Test
    fun distanceIsOnlyAskedForAPlannedStop() {
        fake.emit(reading(DataOrigin.MEASURED, TelemetrySource.OBD2))
        assertEquals(
            CarTripText.ChargingStop(42L, CarTripText.OriginTag.MEASURED),
            CarTripText.fromTelemetry(onRoute(stopAhead = true)) { 42.2 },
        )
        var asked = false
        CarTripText.fromTelemetry(onRoute()) {
            asked = true
            1.0
        }
        assertFalse(asked)
    }

    @Test
    fun actionStripLabelReadsOneSnapshot() {
        fake.emit(reading(DataOrigin.MANUAL, TelemetrySource.MANUAL))
        assertEquals("✎ 80 % → ⚡", VoltVehicle.shortLabel(onRoute(stopAhead = true)))
        assertEquals("✎ 80 %", VoltVehicle.shortLabel(VoltVehicle.snapshot(nowMs = now)))
        fake.emit(reading(DataOrigin.MEASURED, TelemetrySource.CAR_HOST))
        assertEquals("80 % ?", VoltVehicle.shortLabel(onRoute()))
        VoltVehicle.use(null)
        assertNull(VoltVehicle.shortLabel(onRoute()))
    }
}
