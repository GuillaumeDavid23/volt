package fr.hexoria.volt.ev.telemetry

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoltTelemetryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 1_000_000L

    @After
    fun tearDown() = VoltTelemetry.stop()

    private fun records(q: PersistentQueue): List<String> {
        q.roll()
        return q.closedSegments().flatMap { PersistentQueue.readSegment(it) }
    }

    @Test
    fun offByDefaultAndWithoutConsent() {
        assertFalse(VoltTelemetry.active)
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("speed_mps" to 1.0)) // no-op, no crash
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent.OFF, "s", emptyMap()) { now }
        assertFalse(VoltTelemetry.active)
        assertEquals(0L, q.pendingBytes())
    }

    @Test
    fun writesSessionRecordsInOrderWithSamplingAndPrivacy() {
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "abc", mapOf("app_version" to "1.0")) { now }
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 50.123456, "lon" to 2.5, "speed_mps" to 10.0))
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 50.2, "lon" to 2.5)) // < 1 s later: sampled out
        now += 1_000
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 50.3, "lon" to 2.5, "token" to "x"))
        VoltTelemetry.emit("Bad Type")
        VoltTelemetry.stop("test")
        val r = records(q)
        assertEquals(4, r.size)
        assertTrue(
            r[0],
            r[0].startsWith("{\"id\":\"abc:1\",\"sid\":\"abc\",\"seq\":1,") && r[0].contains("session_start"),
        )
        assertTrue(r[1], r[1].contains("\"lat\":50.12,"))
        assertFalse(r[2], r[2].contains("token"))
        assertTrue(
            r[3],
            r[3].contains("session_end") && r[3].contains("\"sampled_out\":1") && r[3].contains("\"rejected\":1"),
        )
    }

    @Test
    fun obdSamplesAreSampledPerSignal() {
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "o", emptyMap()) { now }
        // One e-CMP cycle: voltage and current a few ms apart, both kept; a second voltage within 1 s is not.
        VoltTelemetry.emit(TelemetryTypes.OBD_SAMPLE, mapOf("signal" to "PACK_VOLTAGE", "value" to 390.9))
        VoltTelemetry.emit(TelemetryTypes.OBD_SAMPLE, mapOf("signal" to "PACK_CURRENT", "value" to 0.8))
        VoltTelemetry.emit(TelemetryTypes.OBD_SAMPLE, mapOf("signal" to "PACK_VOLTAGE", "value" to 391.0))
        VoltTelemetry.stop("test")
        val obd = records(q).filter { it.contains("\"type\":\"obd_sample\"") }
        assertEquals(2, obd.size)
    }

    @Test
    fun crashIsWrittenSynchronouslyWithBreadcrumbs() {
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "c", emptyMap()) { now }
        VoltTelemetry.emit(TelemetryTypes.ROUTE_RECALC, mapOf("reason" to "off_route"))
        VoltTelemetry.crash("main", IllegalStateException("boom"))
        val crash = records(q).single { it.contains("\"type\":\"crash\"") }
        assertTrue(crash.contains("IllegalStateException") && crash.contains("boom"))
        assertTrue(crash, crash.contains("route_recalc reason=off_route"))
    }

    /** The writer has taken the last record but not written it yet: the crash waits for it. */
    @Test
    fun crashKeepsTheRecordBeingWritten() {
        val taken = CountDownLatch(1)
        val written = CountDownLatch(1)
        val reason = mapOf<String, Any?>("reason" to "off_route")
        val slow = object : Map<String, Any?> by reason {
            override val entries: Set<Map.Entry<String, Any?>>
                get() {
                    taken.countDown()
                    written.await(5, TimeUnit.SECONDS)
                    return reason.entries
                }
        }
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "c", emptyMap()) { now }
        VoltTelemetry.emit(TelemetryTypes.ROUTE_RECALC, slow)
        assertTrue(taken.await(5, TimeUnit.SECONDS))
        thread {
            Thread.sleep(300)
            written.countDown()
        }
        VoltTelemetry.crash("main", IllegalStateException("boom"))
        val crash = records(q).single { it.contains("\"type\":\"crash\"") }
        assertTrue(crash, crash.contains("route_recalc reason=off_route"))
    }
}
