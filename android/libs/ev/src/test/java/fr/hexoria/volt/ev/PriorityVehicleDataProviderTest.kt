package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriorityVehicleDataProviderTest {
    private var now = 10_000_000L

    private class Fake : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun emit(state: ConnectionState, battery: BatteryState?) = publish(state, battery)
    }

    private fun reading(soc: Double, at: Long, source: TelemetrySource) =
        BatteryState(soc, at, DataOrigin.MEASURED, source = source)

    @Test
    fun firstFreshSourceWinsAndCarHostNeverFeedsCalculations() {
        val obd = Fake()
        val car = Fake()
        val manual = Fake()
        val hub = PriorityVehicleDataProvider(listOf(obd, car, manual), { now })
        hub.start()
        car.emit(ConnectionState.CONNECTED, reading(80.0, now, TelemetrySource.CAR_HOST))
        assertNull(hub.lastBattery)
        manual.emit(ConnectionState.CONNECTED, reading(70.0, now, TelemetrySource.MANUAL))
        assertEquals(70.0, hub.lastBattery!!.socPercent, 1e-9)
        obd.emit(ConnectionState.CONNECTED, reading(65.0, now, TelemetrySource.OBD2))
        assertEquals(65.0, hub.lastBattery!!.socPercent, 1e-9)
        // OBD goes stale: the fresh manual value takes over.
        now += BatteryState.DEFAULT_MAX_AGE_MS + 1
        manual.emit(ConnectionState.CONNECTED, reading(69.0, now, TelemetrySource.MANUAL))
        assertEquals(69.0, hub.lastBattery!!.socPercent, 1e-9)
        assertEquals(TelemetrySource.MANUAL, hub.lastBattery!!.source)
    }
}
