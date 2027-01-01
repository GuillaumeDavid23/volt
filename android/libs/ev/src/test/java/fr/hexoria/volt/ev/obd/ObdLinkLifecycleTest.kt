package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bluetooth link life cycle (audit of 19/12): hung connections, concurrent workers on one adapter, ignition cycles,
 * dormancy that must not block new attempts, retry delays, the driver's "Reconnect". Fake transports only: nothing
 * here proves the behaviour of the real Vgate or of the S26's Bluetooth stack.
 */
class ObdLinkLifecycleTest {
    /** Sockets of one physical adapter, shared by every transport instance that reaches it. */
    private class Adapter {
        val openNow = AtomicInteger()
        val maxOpen = AtomicInteger()
        val connecting = AtomicInteger()
        val maxConnecting = AtomicInteger()
        val opens = AtomicInteger()

        fun opened() {
            opens.incrementAndGet()
            maxOpen.accumulateAndGet(openNow.incrementAndGet(), ::maxOf)
        }
    }

    /**
     * An adapter whose connection attempt hangs until [release] or [close], like BluetoothSocket.connect() on a
     * sleeping adapter: an interrupt does not unblock it, only closing the socket does.
     */
    private class HangingTransport(val adapter: Adapter, key: String = "AA:BB:CC:DD:EE:01") : ObdTransport {
        override val linkKey: String = key
        val started = CountDownLatch(1)

        @Volatile private var abort = CountDownLatch(1)

        @Volatile private var up = false

        override fun open() {
            close()
            val myAbort = CountDownLatch(1).also { abort = it }
            adapter.maxConnecting.accumulateAndGet(adapter.connecting.incrementAndGet(), ::maxOf)
            started.countDown()
            try {
                while (!myAbort.await(LONG_MS, TimeUnit.MILLISECONDS)) Unit
            } catch (_: InterruptedException) {
                // Like the real socket: an interrupt does not end connect(), only close() does.
                myAbort.await()
            } finally {
                adapter.connecting.decrementAndGet()
            }
            throw IOException("read failed, socket might closed or timeout, read ret: -1")
        }

        override fun exchange(command: String, timeoutMs: Long): String = throw IOException("Not connected")

        override fun close() {
            abort.countDown()
            if (up) adapter.openNow.decrementAndGet()
            up = false
        }
    }

    /**
     * The simulator behind an adapter that can be unplugged ([present]) and a car that can be switched off ([carOn]):
     * the Vgate stays powered by the OBD port when the car is off, so the link opens but the car answers NO DATA.
     */
    private class CarTransport(val adapter: Adapter, profile: ObdVehicleProfile, key: String = "AA:BB:CC:DD:EE:02") :
        ObdTransport {
        override val linkKey: String = key
        val sim = SimulatedElm327(profile, latencyMs = 0, sleeper = {})

        @Volatile var present = true

        @Volatile var carOn = true

        @Volatile var openError: Throwable? = null

        /** Atomic: stop() and the worker it ends may close at the same time, and the link is counted once. */
        private val up = AtomicBoolean()

        override fun open() {
            close()
            openError?.let { throw it }
            if (!present) throw IOException("read failed, socket might closed or timeout, read ret: -1")
            sim.open()
            up.set(true)
            adapter.opened()
        }

        override fun exchange(command: String, timeoutMs: Long): String {
            if (!up.get()) throw IOException("Not connected")
            if (!present) throw IOException("Broken pipe")
            sim.scenario = if (carOn) SimulatedElm327.Scenario.NORMAL else SimulatedElm327.Scenario.ASLEEP
            return sim.exchange(command, timeoutMs)
        }

        override fun close() {
            if (up.getAndSet(false)) adapter.openNow.decrementAndGet()
            sim.close()
        }
    }

    private val profile = ObdProfiles.PEUGEOT_E208_2020
    private var now = 5_000_000L
    private val fast = ObdLinkTiming(retryDelaysMs = listOf(20L, 50L), openTimeoutMs = 150L, handoverTimeoutMs = 2_000L)

    private fun threaded(transport: ObdTransport, timing: ObdLinkTiming = fast) =
        ObdVehicleDataProvider(transport, profile, DataOrigin.MEASURED, ObdLog(), timing = timing)

    private fun stepped(transport: ObdTransport) =
        ObdVehicleDataProvider(transport, profile, DataOrigin.MEASURED, ObdLog(clock = { now }), { now }, { now += it })

    /** By identity: a worker left by another test may end at any time, so a count would miss one of ours. */
    private fun workers() = Thread.getAllStackTraces().keys.filterTo(mutableSetOf()) {
        it.isAlive && it.name.startsWith("volt-obd-") &&
            it.name != "volt-obd-watchdog"
    }

    private fun waitFor(timeoutMs: Long = 3_000, what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (!condition()) {
            if (System.nanoTime() > end) throw AssertionError("timed out waiting for $what")
            Thread.sleep(5)
        }
    }

    @Test
    fun stopAbortsAHungConnectionAndLeavesNoWorker() {
        val adapter = Adapter()
        val t = HangingTransport(adapter)
        val obd = threaded(t, fast.copy(openTimeoutMs = 60_000L))
        val before = workers()
        obd.start()
        assertTrue(t.started.await(2, TimeUnit.SECONDS))
        val t0 = System.nanoTime()
        obd.stop()
        waitFor(what = "the hung connection to end") { adapter.connecting.get() == 0 }
        waitFor(what = "the worker to leave") { (workers() - before).isEmpty() }
        assertTrue("aborted in ${(System.nanoTime() - t0) / 1_000_000} ms", System.nanoTime() - t0 < 1_000_000_000L)
        assertEquals(0, adapter.openNow.get())
        assertEquals(ConnectionState.DISCONNECTED, obd.connectionState)
    }

    @Test
    fun watchdogCutsAHungAttemptAndReportsATimeout() {
        val t = HangingTransport(Adapter())
        val obd = threaded(t)
        obd.active = true
        obd.start()
        try {
            waitFor(what = "the watchdog") { obd.lastFailure != null }
            assertEquals(ObdFailureCause.CONNECT_TIMEOUT, obd.lastFailure!!.cause)
            // Shown until the next attempt, a few milliseconds here: it comes back after each one.
            waitFor(what = "the timeout to be shown") { obd.linkState == ObdLinkState.CONNECT_TIMEOUT }
        } finally {
            obd.stop()
        }
    }

    @Test
    fun twoSourcesOfOneAdapterNeverConnectTogether() {
        // The app replaces its source (settings, vehicle change) while the old one is still connecting.
        val adapter = Adapter()
        val first = threaded(HangingTransport(adapter), fast.copy(openTimeoutMs = 60_000L))
        val secondTransport = HangingTransport(adapter)
        val second = threaded(secondTransport, fast.copy(openTimeoutMs = 60_000L))
        first.start()
        waitFor(what = "the first attempt") { adapter.connecting.get() == 1 }
        second.start()
        Thread.sleep(150)
        assertEquals("the second source waits for the adapter", 1, adapter.connecting.get())
        first.stop()
        assertTrue(secondTransport.started.await(2, TimeUnit.SECONDS))
        second.stop()
        waitFor(what = "both to end") { adapter.connecting.get() == 0 }
        assertEquals(1, adapter.maxConnecting.get())
    }

    @Test
    fun twentyQuickRestartsLeaveOneWorkerAndNoSocket() {
        // Background / foreground / Android Auto in quick succession: stop() and start() on the same source.
        val adapter = Adapter()
        val car = CarTransport(adapter, profile, key = "AA:BB:CC:DD:EE:20")
        val obd = threaded(car)
        val before = workers()
        repeat(CYCLES) {
            obd.start()
            Thread.sleep((it % 4).toLong() * 3)
            obd.stop()
        }
        obd.start()
        waitFor(what = "live values after the restarts") { obd.connectionState == ConnectionState.CONNECTED }
        assertEquals(1, (workers() - before).size)
        assertTrue("never two links at once", adapter.maxOpen.get() <= 1)
        obd.stop()
        waitFor(what = "the last worker to leave") { (workers() - before).isEmpty() }
        assertEquals(0, adapter.openNow.get())
        assertEquals(emptyMap<String, Int>(), ObdLinks.openLinks().filterKeys { it == car.linkKey })
    }

    @Test
    fun twentyIgnitionCyclesReconnectAtTheFirstStepAndNeverLeak() {
        val adapter = Adapter()
        val car = CarTransport(adapter, profile)
        val obd = stepped(car)
        obd.active = true // a whole day of driving with navigation on, car stopped and restarted 20 times
        val reconnectMs = mutableListOf<Long>()
        repeat(CYCLES) { cycle ->
            // Car on: live values at the first step after the wake.
            val wokeAt = now
            obd.wake("driving detected")
            obd.pollOnce()
            assertEquals("cycle $cycle", ConnectionState.CONNECTED, obd.connectionState)
            reconnectMs += now - wokeAt
            assertEquals(1, adapter.openNow.get())
            // Car off: silent, then polling stops and the link closes after the grace period.
            car.carOn = false
            while (obd.dormancy == null) {
                now += obd.pollOnce()
            }
            assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, obd.dormancy)
            assertEquals("no socket while the car sleeps (cycle $cycle)", 0, adapter.openNow.get())
            // Nothing is sent while dormant, however long the car stays off.
            val opens = adapter.opens.get()
            now += 3_600_000L
            obd.pollOnce()
            assertEquals(opens, adapter.opens.get())
            car.carOn = true
        }
        assertEquals(CYCLES, adapter.opens.get())
        assertTrue("reconnections ${reconnectMs.max()} ms", reconnectMs.all { it < TARGET_RECONNECT_MS })
        assertEquals(1, adapter.maxOpen.get())
    }

    @Test
    fun aSleepingCarDuringNavigationResumesWhenDrivingStartsAgain() {
        // Charging stop: navigation stays on (active never falls), the car is switched off then on again.
        val car = CarTransport(Adapter(), profile)
        val obd = stepped(car)
        obd.active = true
        obd.pollOnce()
        car.carOn = false
        while (obd.dormancy == null) now += obd.pollOnce()
        car.carOn = true
        obd.active = true // unchanged: no rising edge, so this alone does not wake it
        assertNotNull(obd.dormancy)
        obd.wake("driving detected") // what the app now sends when the phone moves again
        obd.pollOnce()
        assertEquals(ConnectionState.CONNECTED, obd.connectionState)
    }

    @Test
    fun anUnreachableAdapterStopsTryingThenStartingTheSourceTriesAgain() {
        val adapter = Adapter()
        val car = CarTransport(adapter, profile).apply { present = false }
        val obd = stepped(car)
        repeat(ObdVehicleDataProvider.MAX_IDLE_LINK_ATTEMPTS) {
            try {
                obd.pollOnce()
            } catch (e: IOException) {
                obd.onLinkLost(e)
            }
        }
        assertEquals(ObdVehicleDataProvider.Dormancy.LINK_UNAVAILABLE, obd.dormancy)
        assertEquals(ObdFailureCause.UNREACHABLE, obd.lastFailure!!.cause)
        // The car is switched on and the driver opens VoltNav: the source starts and tries again.
        car.present = true
        val before = workers()
        obd.start()
        obd.stop()
        // It may still be opening or closing the link that this test polls itself below.
        waitFor(what = "the worker to leave") { (workers() - before).isEmpty() }
        assertNull("starting the source lifts the dormancy", obd.dormancy)
        obd.pollOnce()
        assertEquals(ConnectionState.CONNECTED, obd.connectionState)
    }

    @Test
    fun retriesFollowTwoFiveTenTwentyThenThirtySeconds() {
        val car = CarTransport(Adapter(), profile).apply { present = false }
        val delays = mutableListOf<Long>()
        lateinit var obd: ObdVehicleDataProvider
        val done = CountDownLatch(1)
        obd = ObdVehicleDataProvider(car, profile, DataOrigin.MEASURED, ObdLog(), { now }, { ms ->
            delays += ms
            now += ms
            if (delays.size == 7) {
                done.countDown()
                throw InterruptedException()
            }
        })
        obd.active = true
        obd.start()
        assertTrue(done.await(5, TimeUnit.SECONDS))
        obd.stop()
        assertEquals(listOf(2_000L, 5_000L, 10_000L, 20_000L, 30_000L, 30_000L, 30_000L), delays)
    }

    @Test
    fun automaticConnectionOffWaitsForTheDriver() {
        val adapter = Adapter()
        val car = CarTransport(adapter, profile)
        val obd = stepped(car)
        obd.automatic = false
        val before = workers()
        obd.start()
        obd.stop()
        // It closes the link on leaving, and could close the one this test opens itself below.
        waitFor(what = "the worker to leave") { (workers() - before).isEmpty() }
        obd.pollOnce()
        obd.active = true
        obd.wake("driving detected")
        obd.pollOnce()
        assertEquals(0, adapter.opens.get())
        obd.wake("driver", byDriver = true)
        obd.pollOnce()
        assertEquals(ConnectionState.CONNECTED, obd.connectionState)
    }

    @Test
    fun reconnectReopensTheLinkWithoutWaitingAndMeasuresIt() {
        val adapter = Adapter()
        val car = CarTransport(adapter, profile)
        val obd = threaded(car)
        obd.start()
        try {
            waitFor(what = "first connection") { obd.connectionState == ConnectionState.CONNECTED }
            val t0 = System.nanoTime()
            obd.reconnect("driver")
            waitFor(what = "the reconnection") {
                adapter.opens.get() == 2 &&
                    obd.connectionState == ConnectionState.CONNECTED
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("reconnected in $ms ms", ms < TARGET_RECONNECT_MS)
            assertTrue(adapter.maxOpen.get() <= 1)
            assertNull(obd.lastFailure)
        } finally {
            obd.stop()
        }
        assertEquals(0, adapter.openNow.get())
    }

    @Test
    fun aDroppedLinkIsReportedAndReopened() {
        val adapter = Adapter()
        val car = CarTransport(adapter, profile)
        val obd = threaded(car)
        obd.active = true
        obd.start()
        try {
            waitFor(what = "first connection") { obd.connectionState == ConnectionState.CONNECTED }
            car.present = false
            obd.adapterDisconnected("ACL disconnected")
            waitFor(what = "the loss") { obd.lastFailure != null }
            assertEquals(ObdFailureCause.LINK_DROPPED, obd.lastFailure!!.cause)
            car.present = true
            waitFor(what = "the reconnection") { obd.connectionState == ConnectionState.CONNECTED }
        } finally {
            obd.stop()
        }
        assertEquals(0, adapter.openNow.get())
    }

    @Test
    fun permissionAndBluetoothOffAreToldApart() {
        val car = CarTransport(Adapter(), profile)
        val obd = stepped(car)
        car.openError = ObdConnectException(ObdFailureCause.BLUETOOTH_OFF, "Bluetooth is off")
        try {
            obd.pollOnce()
        } catch (e: IOException) {
            obd.onLinkLost(e)
        }
        assertEquals(ObdLinkState.PAUSED, obd.linkState)
        assertEquals(ObdFailureCause.BLUETOOTH_OFF, obd.lastFailure!!.cause)
        assertEquals(
            ObdFailureCause.PERMISSION,
            ObdFailureCause.classify(SecurityException("Need android.permission.BLUETOOTH_CONNECT")),
        )
    }

    @Test
    fun androidMessagesAreClassified() {
        fun c(m: String) = ObdFailureCause.classify(IOException(m))
        assertEquals(ObdFailureCause.UNREACHABLE, c("read failed, socket might closed or timeout, read ret: -1"))
        assertEquals(ObdFailureCause.UNREACHABLE, c("Service discovery failed"))
        assertEquals(ObdFailureCause.REFUSED, c("Connection refused"))
        assertEquals(ObdFailureCause.BLUETOOTH_OFF, c("Bluetooth is off"))
        assertEquals(ObdFailureCause.ADAPTER_SILENT, ObdFailureCause.classify(ObdTimeoutException("no prompt")))
        assertEquals(ObdFailureCause.UNKNOWN, c("something else"))
        assertFalse(ObdFailureCause.classify(IOException()) == ObdFailureCause.REFUSED)
    }

    private companion object {
        const val CYCLES = 20
        const val LONG_MS = 50L
        const val TARGET_RECONNECT_MS = 5_000L
    }
}
