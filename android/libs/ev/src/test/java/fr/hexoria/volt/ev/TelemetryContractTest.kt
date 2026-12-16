package fr.hexoria.volt.ev

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules every consumer (phone UI, Android Auto, notifications, routing) relies on. See docs/volt/TELEMETRY.md. */
class TelemetryContractTest {
    @Volatile
    private var now = 80_000_000L

    private class Fake : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun emit(state: ConnectionState, battery: BatteryState?) = publish(state, battery)
    }

    private fun obd(soc: Double, ts: Long = now) =
        BatteryState(soc, ts, DataOrigin.MEASURED, source = TelemetrySource.OBD2)

    @Test
    fun unknownAndCarHostSourcesNeverReachCalculations() {
        val fake = Fake()
        VoltVehicle.use(fake)
        try {
            fake.emit(ConnectionState.CONNECTED, BatteryState(60.0, now, DataOrigin.MEASURED))
            assertNull(VoltVehicle.freshBattery(now))
            assertEquals(TelemetryStatus.WAITING, VoltVehicle.telemetryStatus(now))
            assertEquals("60 % ?", VoltVehicle.shortLabel(nowMs = now))
            fake.emit(
                ConnectionState.CONNECTED,
                BatteryState(60.0, now, DataOrigin.MEASURED, source = TelemetrySource.CAR_HOST),
            )
            assertNull(VoltVehicle.freshBattery(now))
            assertNull(VoltVehicle.rangeKm(now))
            fake.emit(ConnectionState.CONNECTED, obd(60.0))
            assertNotNull(VoltVehicle.freshBattery(now))
        } finally {
            VoltVehicle.use(null)
        }
    }

    @Test
    fun readingFromTheFutureIsStale() {
        val b = obd(60.0, now + 60_000)
        assertTrue(b.isStale(now))
        assertFalse(obd(60.0, now + 2_000).isStale(now))
    }

    @Test
    fun manualEntryHoldsLessWhileDriving() {
        val budget = ManualVehicleDataProvider.drivingBudgetMs(46.0, 13.0)!!
        // 5 % of 46 kWh at 13 kW: about 10.6 min.
        assertEquals(10.6, budget / 60_000.0, 0.1)
        assertNull(ManualVehicleDataProvider.drivingBudgetMs(46.0, 0.0))
        assertEquals(BatteryState.MANUAL_MAX_AGE_MS, ManualVehicleDataProvider.drivingBudgetMs(46.0, 0.1))

        val manual = ManualVehicleDataProvider { now }
        manual.enter(70.0)
        now += 5 * 60_000L
        manual.setDriving(budget)
        assertFalse(manual.lastBattery!!.isStale(now + budget - 1))
        assertTrue(manual.lastBattery!!.isStale(now + budget + 1))
        // Parking again does not give back the time spent driving.
        manual.setDriving(null)
        assertTrue(manual.lastBattery!!.isStale(now + budget + 1))
        // A value typed while driving gets the driving budget straight away.
        manual.setDriving(budget)
        manual.enter(64.0)
        assertTrue(manual.lastBattery!!.isStale(now + budget + 1))
        manual.clear()
        assertNull(manual.lastBattery)
    }

    @Test
    fun stoppedHubForgetsAndIgnoresRefresh() {
        val src = Fake()
        val manual = ManualVehicleDataProvider { now }
        val hub = PriorityVehicleDataProvider(listOf(src, manual)) { now }
        hub.start()
        src.emit(ConnectionState.CONNECTED, obd(50.0))
        assertEquals(50.0, hub.lastBattery!!.socPercent, 1e-9)
        hub.stop()
        assertNull(hub.lastBattery)
        assertNull(hub.activeSource)
        hub.refresh()
        assertNull(hub.lastBattery)
        hub.start()
        assertEquals(50.0, hub.lastBattery!!.socPercent, 1e-9)
    }

    @Test
    fun hubDropsReadingWhenSourcesHaveNone() {
        val manual = ManualVehicleDataProvider { now }
        val hub = PriorityVehicleDataProvider(listOf(Fake(), manual)) { now }
        hub.start()
        manual.enter(40.0)
        assertSame(manual, hub.activeSource)
        manual.clear() // vehicle changed
        assertNull(hub.lastBattery)
        assertNull(hub.activeSource)
    }

    @Test
    fun snapshotStaysConsistentUnderConcurrentSources() {
        val a = Fake()
        val b = Fake()
        val hub = PriorityVehicleDataProvider(listOf(a, b)) { now }
        hub.start()
        val error = AtomicReference<Throwable?>(null)
        val go = CountDownLatch(1)
        val writers = listOf(a, b).mapIndexed { i, src ->
            Thread {
                go.await()
                repeat(2_000) { k ->
                    val state = if (k % 2 == 0) ConnectionState.CONNECTED else ConnectionState.VEHICLE_ASLEEP
                    src.emit(state, obd(10.0 + i * 50 + k % 40))
                }
            }
        }
        val reader = Thread {
            go.await()
            try {
                repeat(4_000) {
                    hub.refresh()
                    val s = hub.snapshot
                    val battery = s.battery ?: return@repeat
                    assertTrue(battery.socPercent in 10.0..100.0)
                    assertSame(battery, s.battery)
                }
            } catch (t: Throwable) {
                error.set(t)
            }
        }
        (writers + reader).forEach { it.start() }
        go.countDown()
        (writers + reader).forEach { it.join(10_000) }
        error.get()?.let { throw it }
        // Settled: the first source is fresh, so it wins, and state and battery agree with it.
        hub.refresh()
        assertSame(a, hub.activeSource)
        assertSame(a.lastBattery, hub.lastBattery)
        assertEquals(a.connectionState, hub.connectionState)
    }

    @Test
    fun snapshotDerivesEverythingFromOneReading() {
        val src = Fake()
        VoltVehicle.use(src)
        try {
            assertEquals(TelemetryStatus.WAITING, VoltVehicle.snapshot(nowMs = now).status)
            src.emit(ConnectionState.CONNECTED, obd(60.0))
            val t = VoltVehicle.snapshot(100.0, 3_600.0, false, now)
            assertTrue(t.usable)
            assertTrue(t.measured)
            assertEquals(DataOrigin.MEASURED, t.origin)
            assertEquals(0L, t.ageMs)
            assertEquals(VoltVehicle.arrivalEstimate(100.0, 3_600.0, false, now), t.arrival)
            assertEquals(VoltVehicle.rangeKm(now)!!, t.rangeKm!!, 1e-9)
            // A later reading does not change a snapshot already taken.
            src.emit(
                ConnectionState.CONNECTED,
                BatteryState(20.0, now, DataOrigin.SIMULATED, source = TelemetrySource.SIMULATOR),
            )
            assertEquals(60.0, t.battery!!.socPercent, 1e-9)
            val sim = VoltVehicle.snapshot(100.0, 3_600.0, false, now)
            assertEquals(TelemetryStatus.LIVE_SIMULATED, sim.status)
            assertTrue(sim.arrival!!.simulated)
            assertFalse(sim.measured)
            // Stale: the reading is kept for display, nothing is estimated from it.
            val stale = VoltVehicle.snapshot(100.0, 3_600.0, false, now + 10 * 60_000L)
            assertEquals(TelemetryStatus.STALE, stale.status)
            assertFalse(stale.usable)
            assertNull(stale.origin)
            assertNull(stale.arrival)
            assertNull(stale.rangeKm)
            assertNotNull(stale.battery)
            // Outside navigation: no arrival.
            assertNull(VoltVehicle.snapshot(nowMs = now).arrival)
        } finally {
            VoltVehicle.use(null)
        }
    }
}
