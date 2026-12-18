package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Outcome
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TelemetryUploaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 0L

    private fun queueWith(records: Int): PersistentQueue {
        val q = PersistentQueue(tmp.newFolder(), segmentRecords = 2)
        repeat(records) { q.append("{\"id\":\"s:$it\"}") }
        q.roll()
        return q
    }

    @Test
    fun sendsOldestFirstAndDeletesOnlyAcknowledged() {
        val q = queueWith(5)
        val bodies = mutableListOf<String>()
        var calls = 0
        val up = TelemetryUploader(q, { b ->
            bodies += b
            if (++calls == 2) SendResult.RETRY else SendResult.OK
        }, { now })
        assertEquals(Outcome.BACKING_OFF, up.runOnce())
        assertEquals(2, q.closedSegments().size) // first sent, second kept
        assertTrue(bodies[0].contains("\"s:0\"") && bodies[0].startsWith("{\"schema\":1,"))
        assertEquals(TelemetryUploader.MIN_BACKOFF_MS, up.backoffMs())
        assertEquals(Outcome.BACKING_OFF, up.runOnce())
        now += TelemetryUploader.MIN_BACKOFF_MS
        assertEquals(Outcome.SENT, up.runOnce())
        assertEquals(0, q.closedSegments().size)
        assertTrue("re-sent the same records, the server dedups by id", bodies[2] == bodies[1])
    }

    @Test
    fun backoffDoublesAndIsCapped() {
        val q = queueWith(2)
        val up = TelemetryUploader(q, { SendResult.RETRY }, { now })
        var last = 0L
        repeat(20) {
            up.runOnce()
            assertTrue(up.backoffMs() >= last)
            last = up.backoffMs()
            now += last
        }
        assertEquals(TelemetryUploader.MAX_BACKOFF_MS, last)
    }

    @Test
    fun rejectedSegmentIsDroppedAndAuthFailureStops() {
        val q = queueWith(4)
        val results = ArrayDeque(listOf(SendResult.REJECTED, SendResult.AUTH_FAILED))
        val up = TelemetryUploader(q, { results.removeFirst() }, { now })
        assertEquals(Outcome.AUTH_FAILED, up.runOnce())
        assertEquals(1, up.rejectedSegments)
        assertEquals(1, q.closedSegments().size)
    }
}
