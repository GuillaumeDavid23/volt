package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkQualityTest {
    private var now = 5_000_000L

    @Test
    fun classificationRules() {
        fun k(r: LinkLossReason, moving: Boolean, silent: Boolean = false) = LinkEvent.classify(r, moving, silent)
        assertEquals(LinkLossKind.NORMAL, k(LinkLossReason.STOPPED, moving = true))
        assertEquals(LinkLossKind.NORMAL, k(LinkLossReason.VEHICLE_ASLEEP, moving = false))
        assertEquals(LinkLossKind.NORMAL, k(LinkLossReason.LINK_ERROR, moving = false))
        assertEquals(LinkLossKind.ABNORMAL, k(LinkLossReason.LINK_ERROR, moving = true))
        assertEquals(LinkLossKind.ABNORMAL, k(LinkLossReason.POLL_FAILURES, moving = false))
        assertEquals(LinkLossKind.NORMAL, k(LinkLossReason.POLL_FAILURES, moving = false, silent = true))
        assertEquals(LinkLossKind.ABNORMAL, k(LinkLossReason.POLL_FAILURES, moving = true, silent = true))
    }

    @Test
    fun reconnectTimeAndSummary() {
        val q = LinkQuality()
        q.lost(1_000, LinkLossReason.LINK_ERROR, moving = true, carWasSilent = false, detail = "socket closed")
        q.attemptFailed()
        q.attemptFailed()
        assertEquals(7_000L, q.up(8_000))
        q.lost(20_000, LinkLossReason.STOPPED, moving = false, carWasSilent = false, detail = null)
        assertNull(q.up(90_000)) // a restart after a stop is not a reconnection
        val s = q.summary()
        assertEquals(2, s.losses)
        assertEquals(1, s.abnormal)
        assertEquals(1, s.abnormalWhileMoving)
        assertEquals(2, s.failedAttempts)
        assertEquals(7_000L, s.maxReconnectMs)
        assertTrue(s.lines().first().contains("abnormal 1 (while moving 1)"))
    }

    @Test
    fun journalTextRoundTrip() {
        val e = LinkEvent(1, LinkLossReason.POLL_FAILURES, LinkLossKind.ABNORMAL, true, "5 failed")
        val back = LinkQuality.parse(1, e.journalText())!!
        assertEquals(e.copy(detail = null), back)
    }

    /** A transport whose link can be cut and refused, around the simulator. */
    private class Flaky(private val inner: ObdTransport) : ObdTransport by inner {
        var broken = false
        var refuse = false
        var opens = 0

        override fun open() {
            opens++
            if (refuse) throw IOException("connect refused")
            inner.open()
        }

        override fun exchange(command: String, timeoutMs: Long): String {
            if (broken) throw IOException("socket closed")
            return inner.exchange(command, timeoutMs)
        }
    }

    private fun provider(t: ObdTransport) = ObdVehicleDataProvider(
        t,
        ObdProfiles.PEUGEOT_E208_2020,
        DataOrigin.MEASURED,
        ObdLog(clock = { now }),
        { now },
        { now += it },
    )

    @Test
    fun providerTellsLossesWhileMovingFromParkedOnesAndIgnoresFailedReopens() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val t = Flaky(SimulatedElm327(profile, latencyMs = 0, sleeper = {}))
        val p = provider(t)
        val seen = mutableListOf<LinkEvent>()
        val ups = mutableListOf<Long?>()
        p.measurementListener = object : ObdMeasurementListener {
            override fun onLinkLoss(event: LinkEvent) {
                seen += event
            }

            override fun onLinkUp(atMs: Long, reconnectMs: Long?) {
                ups += reconnectMs
            }
        }
        p.active = true // navigating
        p.pollOnce()
        t.broken = true
        now += 10_000
        val e = runCatching { p.pollOnce() }.exceptionOrNull() as IOException
        p.onLinkLost(e)
        // Two failed reopens while the adapter is out of reach: not losses.
        t.broken = false
        t.refuse = true
        repeat(2) {
            now += 2_000
            p.onLinkLost(runCatching { p.pollOnce() }.exceptionOrNull() as IOException)
        }
        t.refuse = false
        now += 3_000
        p.pollOnce()
        // Parked now: the next loss is normal.
        p.active = false
        t.broken = true
        now += 10_000
        p.onLinkLost(runCatching { p.pollOnce() }.exceptionOrNull() as IOException)
        val s = p.linkQuality.summary()
        assertEquals(2, s.losses)
        assertEquals(2, s.failedAttempts)
        assertEquals(LinkLossKind.ABNORMAL, seen[0].kind)
        assertTrue(seen[0].moving)
        assertEquals(LinkLossKind.NORMAL, seen[1].kind)
        assertFalse(seen[1].moving)
        assertEquals(listOf(null, 7_000L), ups)
        val summary = ObdJournalSummary.of(p.log.snapshot())
        assertEquals(1, summary.linkLosses[LinkLossKind.ABNORMAL])
        assertEquals(1, summary.linkLossesWhileMoving)
        assertTrue(p.log.export(emptyList()).contains("# summary link_losses normal=1 abnormal=1"))
    }

    @Test
    fun stopAndDormancyAreNormal() {
        val profile = ObdProfiles.PEUGEOT_E208_2020
        val sim = SimulatedElm327(profile, latencyMs = 0, sleeper = {})
        val p = provider(sim)
        p.pollOnce()
        sim.scenario = SimulatedElm327.Scenario.ASLEEP
        repeat(4) {
            now += ObdVehicleDataProvider.ASLEEP_PROBE_MS
            p.pollOnce()
        }
        assertEquals(ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP, p.dormancy)
        val events = p.linkQuality.events()
        assertEquals(listOf(LinkLossReason.VEHICLE_ASLEEP), events.map { it.reason })
        assertEquals(LinkLossKind.NORMAL, events.single().kind)
    }
}
