package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ManualAndPriorityTest {
    private var now = 50_000_000L

    private class Fake : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun emit(state: ConnectionState, battery: BatteryState?) = publish(state, battery)
    }

    @Test
    fun manualEntryExpiresAndIsNeverShownAsMeasured() {
        val manual = ManualVehicleDataProvider { now }
        manual.enter(62.0)
        val b = manual.lastBattery!!
        assertEquals(DataOrigin.MANUAL, b.origin)
        assertEquals(TelemetrySource.MANUAL, b.source)
        now += 29 * 60_000L
        assertEquals(false, b.isStale(now))
        now += 2 * 60_000L
        assertEquals(true, b.isStale(now))
    }

    @Test
    fun obdTakesOverManualAndManualTakesOverStaleObdWithoutLooping() {
        val obd = Fake()
        val manual = ManualVehicleDataProvider { now }
        val hub = PriorityVehicleDataProvider(listOf(obd, manual)) { now }
        var updates = 0
        hub.addListener { _, _ -> updates++ }
        hub.start()
        manual.enter(70.0)
        assertSame(manual, hub.activeSource)
        obd.emit(ConnectionState.CONNECTED, BatteryState(66.0, now, DataOrigin.MEASURED, source = TelemetrySource.OBD2))
        assertSame(obd, hub.activeSource)
        assertEquals(66.0, hub.lastBattery!!.socPercent, 1e-9)
        // OBD silent for 3 min: the manual entry (still within 30 min) is used, with its own age.
        now += 3 * 60_000L
        hub.refresh()
        assertSame(manual, hub.activeSource)
        assertEquals(70.0, hub.lastBattery!!.socPercent, 1e-9)
        // Refreshing with nothing new publishes nothing: listeners cannot loop on refresh().
        val before = updates
        repeat(5) { hub.refresh() }
        assertEquals(before, updates)
        // Everything stale: the newest reading is kept for display only.
        now += 40 * 60_000L
        hub.refresh()
        assertEquals(true, hub.lastBattery!!.isStale(now))
    }

    @Test
    fun voltVehicleFallsBackToManualThenToNothing() {
        val obd = Fake()
        val manual = ManualVehicleDataProvider { now }
        VoltVehicle.use(PriorityVehicleDataProvider(listOf(obd, manual)) { now })
        try {
            assertEquals(TelemetryStatus.WAITING, VoltVehicle.telemetryStatus(now))
            manual.enter(55.0)
            assertEquals(TelemetryStatus.MANUAL, VoltVehicle.telemetryStatus(now))
            assertEquals("✎ 55 %", VoltVehicle.shortLabel(nowMs = now))
            now += BatteryState.MANUAL_MAX_AGE_MS + 1
            assertNull(VoltVehicle.freshBattery(now))
            assertEquals(TelemetryStatus.STALE, VoltVehicle.telemetryStatus(now))
            assertEquals("✎ 55 % ?", VoltVehicle.shortLabel(nowMs = now))
            assertEquals("55 % ?", VoltVehicle.levelLabel(VoltVehicle.snapshot(nowMs = now)))
            assertFalse(VoltVehicle.isMeasured(VoltVehicle.snapshot(nowMs = now)))
        } finally {
            VoltVehicle.use(null)
        }
    }
}
