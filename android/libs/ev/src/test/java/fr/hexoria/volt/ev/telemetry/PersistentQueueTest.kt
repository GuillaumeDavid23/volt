package fr.hexoria.volt.ev.telemetry

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PersistentQueueTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rollsSegmentsAndSurvivesReopen() {
        val dir = tmp.newFolder()
        val q = PersistentQueue(dir, segmentRecords = 2)
        repeat(5) { q.append("{\"n\":$it}") }
        q.flush()
        assertEquals(2, q.closedSegments().size)
        q.roll()
        val reopened = PersistentQueue(dir, segmentRecords = 2)
        val all = reopened.closedSegments().flatMap { PersistentQueue.readSegment(it) }
        assertEquals((0..4).map { "{\"n\":$it}" }, all)
        reopened.append("{\"n\":5}")
        reopened.roll()
        assertEquals(4, reopened.closedSegments().size)
    }

    @Test
    fun skipsLineCutByACrash() {
        val f = File(tmp.newFolder(), "seg-1.jsonl")
        f.writeText("{\"a\":1}\n{\"b\":2}\n{\"c\":")
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), PersistentQueue.readSegment(f))
    }

    @Test
    fun dropsOldestSegmentsWhenFull() {
        val q = PersistentQueue(tmp.newFolder(), maxBytes = 300, segmentBytes = 100, segmentRecords = 1000)
        val line = "{\"x\":\"" + "a".repeat(40) + "\"}"
        repeat(20) { q.append(line) }
        q.roll()
        assertTrue("bounded: ${q.pendingBytes()}", q.pendingBytes() <= 300)
        assertTrue(q.droppedRecords > 0)
    }

    @Test
    fun clearRemovesEverything() {
        val q = PersistentQueue(tmp.newFolder())
        q.append("{}")
        q.clear()
        assertEquals(0L, q.pendingBytes())
    }
}
