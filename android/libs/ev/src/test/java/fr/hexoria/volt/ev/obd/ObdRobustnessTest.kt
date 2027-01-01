package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Second ChatGPT review of PR #9: revocation, approval scope, late answers. */
class ObdRobustnessTest {
    private var now = 2_000_000L

    private class NoDrain(private val inner: ObdTransport) : ObdTransport by inner {
        override fun drain(maxMs: Long) = Unit
    }

    /**
     * A provider as a hub source without its polling thread: the test runs [ObdVehicleDataProvider.pollOnce] itself.
     * Started by [VoltVehicle.use], the real loop would poll concurrently and move [now] through the test's sleeper.
     */
    private class NoThread(inner: VehicleDataProvider) : VehicleDataProvider by inner {
        override fun start() = Unit

        override fun stop() = Unit
    }

    private fun sim(profile: ObdVehicleProfile) = SimulatedElm327(profile, latencyMs = 0, sleeper = {})

    private fun provider(transport: ObdTransport, profile: ObdVehicleProfile, origin: DataOrigin) =
        ObdVehicleDataProvider(transport, profile, origin, ObdLog(clock = { now }), { now }, { now += it })

    @Test
    fun revocationWithdrawsThePublishedLevelAtOnce() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val obd = provider(sim(profile), profile, DataOrigin.MEASURED)
        val manual = ManualVehicleDataProvider { now }
        val hub = PriorityVehicleDataProvider(listOf(NoThread(obd), manual)) { now }
        VoltVehicle.use(hub)
        try {
            obd.navigationApproved = true
            obd.pollOnce()
            assertEquals(DataTrust.APPROVED_BY_DRIVER, obd.lastBattery!!.trust)
            assertEquals(profile.vehicleId, obd.lastBattery!!.vehicleId)
            val during = VoltVehicle.snapshot(50.0, 2_400.0, false, now)
            assertTrue(during.usable)
            assertNotNull(during.arrival)
            // Revoked while an estimate is shown: the next read has nothing from OBD2, no waiting for expiry.
            obd.navigationApproved = false
            assertNull(obd.lastBattery)
            assertNull(hub.lastBattery)
            val after = VoltVehicle.snapshot(50.0, 2_400.0, false, now)
            assertFalse(after.usable)
            assertNull(after.arrival)
            assertEquals(TelemetryStatus.WAITING, after.status)
            // The snapshot taken before keeps describing what was shown then.
            assertNotNull(during.arrival)
            // Next poll still reads for the lab but publishes nothing.
            now += 11_000
            obd.pollOnce()
            assertNull(obd.lastBattery)
            assertNotNull(obd.readings[Signal.SOC_DISPLAY])
            // A typed level takes over immediately.
            manual.enter(55.0)
            assertSame(manual, hub.activeSource)
        } finally {
            VoltVehicle.use(null)
        }
    }

    @Test
    fun revokingDoesNotTouchSimulatedOrManualLevels() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val obd = provider(sim(profile), profile, DataOrigin.SIMULATED)
        obd.pollOnce()
        assertEquals(DataTrust.SIMULATED, obd.lastBattery!!.trust)
        obd.navigationApproved = false
        assertNotNull(obd.lastBattery)
    }

    @Test
    fun fingerprintTracksWhatTheApprovalWasGivenFor() {
        val fps = ObdProfiles.ALL.map { it.fingerprint }
        assertEquals(fps.size, fps.toSet().size)
        val e208 = ObdProfiles.PEUGEOT_E208_2020
        assertEquals(e208.fingerprint, e208.fingerprint)
        val bumped = ObdVehicleProfile(
            e208.id,
            e208.displayName,
            e208.generationNote,
            e208.energyProfile,
            e208.init,
            e208.requests,
            e208.navigationSoc,
            decoderVersion = e208.decoderVersion + 1,
        )
        assertNotEquals(e208.fingerprint, bumped.fingerprint)
        val fewer = ObdVehicleProfile(
            e208.id,
            e208.displayName,
            e208.generationNote,
            e208.energyProfile,
            e208.init,
            e208.requests.drop(1),
        )
        assertNotEquals(e208.fingerprint, fewer.fingerprint)

        val approval = ObdApproval.first(e208, "AA:BB:CC:DD:EE:FF", now, 64)
        assertTrue(approval.covers(e208, "aa:bb:cc:dd:ee:ff"))
        assertFalse(approval.covers(bumped, "AA:BB:CC:DD:EE:FF"))
        assertFalse(approval.covers(e208, "11:22:33:44:55:66"))
        assertFalse(approval.covers(e208, null))
        assertFalse(approval.covers(ObdProfiles.PEUGEOT_E208_2023, "AA:BB:CC:DD:EE:FF"))
        val more = approval.withComparison(31).withComparison(64)
        assertEquals(listOf(31, 64), more.comparisonsSoc)
        assertEquals(33, more.spreadPoints)
        assertEquals(more, ObdApproval.decode(more.encode()))
        assertNull(ObdApproval.decode(null))
        assertNull(ObdApproval.decode("1765900000000"))
        assertNull(ObdApproval.decode("a1|x|y|notanumber|1"))
        assertNull(ObdApproval.decode("a1|x|y|1|1,z"))
    }

    @Test
    fun lateAnswersAreDrainedAndNeverDecodedAsAnotherRequest() {
        for (drain in listOf(true, false)) {
            val profile = ObdProfiles.PEUGEOT_E208_2020
            val sim = sim(profile).apply { scenario = SimulatedElm327.Scenario.LATE }
            val transport = if (drain) sim else NoDrain(sim)
            val p = provider(transport, profile, DataOrigin.SIMULATED)
            repeat(20) {
                try {
                    p.pollOnce()
                } catch (e: java.io.IOException) {
                    // Without resync every answer is the previous one's: all rejected, so the link is reopened.
                    p.onLinkLost(e)
                }
                now += 61_000
            }
            assertTrue("timeouts expected", p.stats.timeouts > 0)
            if (drain) {
                assertTrue(sim.drains > 0)
                assertEquals(0, p.stats.reconnections)
            } else {
                assertTrue(p.stats.invalidAnswers > 0)
            }
            // Whatever arrived late, each value is the one its own request asks for.
            val r = p.readings
            assertEquals(64.0, r.getValue(Signal.SOC_DISPLAY).value, 0.01)
            r[Signal.SOH]?.let { assertEquals(96.5, it.value, 0.1) }
            r[Signal.PACK_VOLTAGE]?.let { assertEquals(352.0, it.value, 0.1) }
            r[Signal.BATTERY_TEMP_AVG]?.let { assertEquals(17.0, it.value, 0.1) }
            if (drain) assertEquals(ConnectionState.CONNECTED, p.connectionState)
        }
    }

    @Test
    fun aSleepingCarIsNoLongerQueriedAtAllAfterTheGracePeriod() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { scenario = SimulatedElm327.Scenario.ASLEEP }
        val sent = mutableListOf<String>()
        var closed = 0
        val counting = object : ObdTransport by sim {
            override fun exchange(command: String, timeoutMs: Long): String {
                sent += command
                return sim.exchange(command, timeoutMs)
            }

            override fun close() {
                closed++
                sim.close()
            }
        }
        val q = provider(counting, profile, DataOrigin.SIMULATED)
        val end = now + 2 * 3_600_000L
        while (now < end) {
            now += q.pollOnce()
        }
        // One full cycle finds the car silent, two probes in the next minute (car switched off and on again), then
        // nothing at all for two hours.
        assertEquals(profile.requests.size + 2, sent.count { it.startsWith("22") })
        assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, q.dormancy)
        assertTrue("link closed so the adapter can sleep", closed > 0)
        val before = sent.size
        q.pollNow() // a refresh request does not restart a stopped poller
        now += 600_000
        q.pollOnce()
        assertEquals(before, sent.size)
        // Navigation or driving starts: polling resumes, the car answers.
        sim.scenario = SimulatedElm327.Scenario.NORMAL
        q.active = true
        assertEquals(null, q.dormancy)
        q.pollOnce()
        assertEquals(ConnectionState.CONNECTED, q.connectionState)
    }

    @Test
    fun aWakeWithTheCarStillAsleepStopsAgainAfterOneGracePeriod() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { scenario = SimulatedElm327.Scenario.ASLEEP }
        val q = provider(sim, profile, DataOrigin.SIMULATED)
        repeat(4) { now += q.pollOnce() }
        assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, q.dormancy)
        now += 3_600_000
        q.wake("lab")
        var probes = 0
        while (q.dormancy == null && probes < 10) {
            now += q.pollOnce()
            probes++
        }
        assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, q.dormancy)
        assertTrue("probes=$probes", probes in 2..4)
    }

    @Test
    fun aMissingAdapterIsRetriedWhileDrivingButNotForeverWhenParked() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile)
        val q = provider(sim, profile, DataOrigin.SIMULATED)
        q.active = true
        repeat(20) { q.onLinkLost(IOException("adapter unreachable")) }
        assertEquals("driving: keep retrying", null, q.dormancy)
        q.active = false
        repeat(ObdVehicleDataProvider.MAX_IDLE_LINK_ATTEMPTS) { q.onLinkLost(IOException("adapter unreachable")) }
        assertEquals(ObdVehicleDataProvider.Dormancy.LINK_UNAVAILABLE, q.dormancy)
        q.wake("bluetooth on")
        q.pollOnce()
        assertEquals(ConnectionState.CONNECTED, q.connectionState)
    }

    @Test
    fun aSuddenJumpIsHeldUntilASecondReadConfirmsIt() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = sim(profile).apply { state.socPercent = 60.0 }
        val p = provider(sim, profile, DataOrigin.SIMULATED)
        p.pollOnce()
        assertEquals(60.0, p.lastBattery!!.socPercent, 0.01)
        sim.state.socPercent = 30.0
        now += 11_000
        p.pollOnce()
        assertEquals(60.0, p.lastBattery!!.socPercent, 0.01) // held back
        now += 11_000
        p.pollOnce()
        assertEquals(30.0, p.lastBattery!!.socPercent, 0.01) // confirmed
        // Small changes pass at once.
        sim.state.socPercent = 29.0
        now += 11_000
        p.pollOnce()
        assertEquals(29.0, p.lastBattery!!.socPercent, 0.01)
    }

    /** Answers [answer] to every request to the car while it is set, as the simulator otherwise. */
    private class Forced(private val inner: SimulatedElm327) : ObdTransport by inner {
        var answer: ((String) -> String)? = null
        var opened = 0

        override fun open() {
            opened++
            inner.open()
        }

        override fun exchange(command: String, timeoutMs: Long): String =
            answer?.takeIf { !command.startsWith("AT") }?.invoke(command) ?: inner.exchange(command, timeoutMs)
    }

    /** The car refuses every reading, ignition off for instance: it answers, so the link is kept. */
    @Test
    fun refusalsNeverReopenTheLink() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val adapter = Forced(sim(profile)).apply { answer = { "694037F2222\r\r" } }
        val obd = provider(adapter, profile, DataOrigin.MEASURED)
        repeat(20) {
            obd.pollOnce()
            now += 61_000
        }
        assertEquals(1, adapter.opened)
        assertNull(obd.lastBattery)
    }

    /** Low voltage restarts the adapter: without its settings it would answer NO DATA and the car look asleep. */
    @Test
    fun anAdapterThatRestartedIsSetUpAgain() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val adapter = Forced(sim(profile))
        val obd = provider(adapter, profile, DataOrigin.MEASURED)
        obd.pollOnce()
        adapter.answer = { "$it\rNO DATA\r\r" }
        now += 61_000
        val lost = runCatching { obd.pollOnce() }.exceptionOrNull()
        assertTrue("$lost", lost is ObdLinkLossException)
        obd.onLinkLost(lost as IOException)
        adapter.answer = null
        obd.pollOnce()
        assertEquals(2, adapter.opened)
        assertEquals(ConnectionState.CONNECTED, obd.connectionState)
    }
}
