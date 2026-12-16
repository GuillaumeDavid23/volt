package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ObdProviderTest {
    private var now = 1_000_000L

    /** Records every command so tests can check nothing but reads were sent. */
    private class Recording(private val inner: ObdTransport) : ObdTransport by inner {
        val sent = mutableListOf<String>()

        override fun exchange(command: String, timeoutMs: Long): String {
            sent += command
            return inner.exchange(command, timeoutMs)
        }
    }

    private fun provider(profile: ObdVehicleProfile, sim: SimulatedElm327, origin: DataOrigin = DataOrigin.SIMULATED) =
        ObdVehicleDataProvider(Recording(sim), profile, origin, ObdLog(clock = { now }), { now }, { now += it })

    private fun sim(profile: ObdVehicleProfile) = SimulatedElm327(profile, latencyMs = 0, sleeper = {})

    @Test
    fun ecmpFullCycleThroughSimulator() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { state.socPercent = 42.5 }
        val p = provider(profile, sim, DataOrigin.MEASURED)
        val csv = mutableListOf<String>()
        p.recorder = { csv += it }
        p.pollOnce()
        assertEquals(ConnectionState.CONNECTED, p.connectionState)
        // Documented but not approved by the driver: the lab sees it, navigation does not.
        assertNull(p.lastBattery)
        assertEquals(42.5, p.readings.getValue(Signal.SOC_DISPLAY).value, 0.01)
        assertTrue(csv.any { it.contains(",reading,SOC_DISPLAY,42.500,%,CROSS_CHECKED,MEASURED,ecmp-D410,false,") })
        assertTrue(csv.first().contains(",event,link_up,"))
        // The driver compared with the dashboard and approved it in the lab.
        p.navigationApproved = true
        now += 11_000
        p.pollOnce()
        val battery = p.lastBattery!!
        assertEquals(42.5, battery.socPercent, 0.01)
        assertEquals(DataOrigin.MEASURED, battery.origin)
        // Single-source values are read for the lab but never handed to navigation.
        assertNull(battery.sohPercent)
        assertNull(battery.packVoltageV)
        assertNotNull(p.readings[Signal.SOH])
        assertEquals(96.5, p.readings.getValue(Signal.SOH).value, 0.1)
        assertEquals(17.0, p.readings.getValue(Signal.BATTERY_TEMP_AVG).value, 0.1)
        assertEquals(PidConfidence.SINGLE_SOURCE, p.readings.getValue(Signal.SOH).confidence)
        assertEquals(fr.hexoria.volt.ev.TelemetrySource.OBD2, battery.source)
        assertTrue(csv.last().endsWith(",true,") || csv.any { it.contains("SOC_DISPLAY") && it.contains(",true,") })
        assertTrue(p.stats.adapterVersion!!.startsWith("ELM327"))
    }

    @Test
    fun onlyReadCommandsReachTheAdapter() {
        ObdProfiles.ALL.forEach { profile ->
            val rec = Recording(sim(profile))
            val p = ObdVehicleDataProvider(rec, profile, DataOrigin.SIMULATED, ObdLog(), { now }, { now += it })
            repeat(3) {
                p.pollOnce()
                now += 61_000
            }
            assertTrue(rec.sent.isNotEmpty())
            rec.sent.forEach { assertTrue("${profile.id}: $it", Elm327.isAllowed(it)) }
            rec.sent.filterNot { it.startsWith("AT") }.forEach { assertTrue(it, it.startsWith("22")) }
        }
    }

    @Test
    fun konaMultiFrameThroughSimulator() {
        val profile = ObdProfiles.HYUNDAI_KONA_EV_GEN1
        val sim = sim(profile).apply {
            state.socPercent = 71.0
            state.packCurrentA = -12.3
            state.packVoltageV = 371.2
        }
        val p = provider(profile, sim)
        p.pollOnce()
        assertEquals(71.0, p.lastBattery!!.socPercent, 0.01)
        assertEquals(DataOrigin.SIMULATED, p.lastBattery!!.origin)
        assertEquals(-12.3, p.readings.getValue(Signal.PACK_CURRENT).value, 0.01)
        assertEquals(371.2, p.readings.getValue(Signal.PACK_VOLTAGE).value, 0.01)
        assertEquals(96.5, p.readings.getValue(Signal.SOH).value, 0.01)
        // Cross-checked values may reach navigation.
        assertEquals(371.2, p.lastBattery!!.packVoltageV!!, 0.01)
        assertEquals(96.5, p.lastBattery!!.sohPercent!!, 0.01)
    }

    @Test
    fun measuredValuesNeedApprovalEvenForAssumedProfiles() {
        val profile = ObdProfiles.HYUNDAI_KONA_EV_GEN2_48
        val p = provider(profile, sim(profile), DataOrigin.MEASURED)
        p.pollOnce()
        assertEquals(ConnectionState.CONNECTED, p.connectionState)
        assertNull(p.lastBattery)
        assertEquals(PidConfidence.ASSUMED, p.readings.getValue(Signal.SOC_DISPLAY).confidence)
    }

    @Test
    fun asleepKeepsLastReadingAndProbesSlowly() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile)
        val rec = Recording(sim)
        val p = ObdVehicleDataProvider(rec, profile, DataOrigin.SIMULATED, ObdLog(), { now }, { now += it })
        p.pollOnce()
        val soc = p.lastBattery!!.socPercent
        now += 11_000
        sim.scenario = SimulatedElm327.Scenario.ASLEEP
        p.pollOnce()
        assertEquals(ConnectionState.VEHICLE_ASLEEP, p.connectionState)
        assertEquals(soc, p.lastBattery!!.socPercent, 1e-9)
        rec.sent.clear()
        now += 11_000
        val wait = p.pollOnce()
        assertTrue("no probe before the slow interval", rec.sent.isEmpty())
        assertTrue(wait > 10_000)
        now += ObdVehicleDataProvider.ASLEEP_PROBE_MS
        p.pollOnce()
        assertEquals(listOf("22D4101"), rec.sent) // one probe, not the whole list
        // The car wakes up: everything is read again at once.
        sim.scenario = SimulatedElm327.Scenario.NORMAL
        sim.state.socPercent = 30.0
        now += ObdVehicleDataProvider.ASLEEP_PROBE_MS
        p.pollOnce()
        assertEquals(ConnectionState.CONNECTED, p.connectionState)
        rec.sent.clear()
        p.pollOnce()
        assertTrue(rec.sent.contains("22D8601"))
        assertEquals(30.0, p.lastBattery!!.socPercent, 0.01)
    }

    @Test
    fun flakyAnswersAreCountedNotPublished() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { scenario = SimulatedElm327.Scenario.FLAKY }
        val p = provider(profile, sim)
        repeat(12) {
            try {
                p.pollOnce()
            } catch (e: IOException) {
                fail("flaky but alive link should not be dropped: ${e.message}")
            }
            now += 61_000
        }
        assertTrue(p.stats.invalidAnswers + p.stats.timeouts > 0)
        assertTrue(p.stats.validAnswers > 0)
        p.readings.values.forEach { assertTrue(it.value in 0.0..1000.0) }
        assertTrue(p.log.snapshot().any { it.kind == ObdLogEntry.Kind.ERROR })
    }

    @Test
    fun linkLossThrowsAndReconnects() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { scenario = SimulatedElm327.Scenario.DROPS }
        val p = provider(profile, sim)
        var drops = 0
        repeat(10) {
            try {
                p.pollOnce()
            } catch (e: IOException) {
                drops++
                p.onLinkLost(e) // what the worker loop does
                assertEquals(ConnectionState.DISCONNECTED, p.connectionState)
            }
            now += 11_000
        }
        assertTrue(drops > 0)
        assertEquals(drops, p.stats.reconnections)
        assertNotNull(p.lastBattery)
    }

    @Test
    fun threadedLoopPublishesAndStops() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val p = ObdVehicleDataProvider(sim(profile), profile, DataOrigin.SIMULATED)
        val latch = java.util.concurrent.CountDownLatch(1)
        p.addListener { state, battery -> if (state == ConnectionState.CONNECTED && battery != null) latch.countDown() }
        p.start()
        assertTrue(latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
        p.stop()
        assertEquals(ConnectionState.DISCONNECTED, p.connectionState)
    }

    @Test
    fun csvRowsAreWellFormed() {
        val r =
            ObdReading(Signal.PACK_CURRENT, -12.5, 0L, PidConfidence.SINGLE_SOURCE, DataOrigin.MEASURED, "ecmp-D816")
        val line = ObdCsv.reading(r, "s1", "peugeot-e208-2020", false)
        assertEquals(
            "1970-01-01T00:00:00.000Z,0,s1,peugeot-e208-2020,reading,PACK_CURRENT,-12.500,A,SINGLE_SOURCE,MEASURED," +
                "ecmp-D816,false,",
            line,
        )
        assertEquals(ObdCsv.HEADER.split(",").size, line.split(",").size)
        val event = ObdCsv.event(0L, "s1", "p", "link_lost", "BLE 00:11:22:33:44:55, \"lost\"")
        assertTrue(event.endsWith("\"BLE XX:XX:XX:XX:XX:XX, \"\"lost\"\"\""))
    }
}
