package fr.hexoria.volt.ev.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExitRecordsTest {
    private fun exit(ts: Long, reason: Int) = ExitRecord(ts, reason, 0, "desc", 100, 1000, 2000, "fr.hexoria.volt")

    @Test
    fun firstStartRecordsAllAbnormalHistoryOldestFirst() {
        val history = listOf(exit(300, 5), exit(100, 4), exit(200, 10), exit(250, 6), exit(50, 3))
        val kept = ExitRecords.toRecord(history, lastRecordedMs = 0)
        assertEquals(listOf(50L, 100L, 250L, 300L), kept.map { it.timestampMs })
        assertEquals(300L, ExitRecords.watermark(history, 0))
    }

    @Test
    fun laterStartsOnlyRecordNewExits() {
        val history = listOf(exit(300, 5), exit(100, 4), exit(400, 6))
        assertEquals(listOf(400L), ExitRecords.toRecord(history, lastRecordedMs = 300).map { it.timestampMs })
        assertEquals(emptyList<ExitRecord>(), ExitRecords.toRecord(history, lastRecordedMs = 400))
        assertEquals(400L, ExitRecords.watermark(emptyList(), 400))
    }

    @Test
    fun normalExitsAreLeftOut() {
        for (reason in listOf(1, 8, 10, 11, 15, 16)) assertFalse(ExitRecords.isAbnormal(reason))
        for (reason in listOf(2, 3, 4, 5, 6, 9)) assertTrue(ExitRecords.isAbnormal(reason))
        assertTrue(ExitRecords.hasTrace(6))
        assertTrue(ExitRecords.hasTrace(5))
        assertFalse(ExitRecords.hasTrace(4))
    }

    @Test
    fun formatHasTheUsefulFields() {
        // 2026-12-17 17:53:12 UTC, around the road test.
        val r = ExitRecord(1_797_530_000_000, 5, 6, "crash", 125, 812_000, 950_000, "fr.hexoria.volt.debug")
        val text = ExitRecords.format(r, "2026.12.17 (42)", "samsung SM-S948B, API 36")
        assertTrue(text, text.contains("reason: CRASH_NATIVE (5)"))
        assertTrue(text, text.contains("importance: 125 (foreground service)"))
        assertTrue(text, text.contains("pss: 812000 kB, rss: 950000 kB"))
        assertTrue(ExitRecords.fileStem(r).startsWith("exit-2026"))
        assertTrue(ExitRecords.fileStem(r).endsWith("-CRASH_NATIVE"))
    }

    @Test
    fun javaCrashAndTruncation() {
        val text = ExitRecords.formatJavaCrash(0, "main", "x".repeat(10), "v", "d")
        assertTrue(text.endsWith("xxxxxxxxxx"))
        assertEquals("ab\n[… truncated, 4 chars]", ExitRecords.truncate("abcd", 2))
        assertEquals("java-crash-19700101-000000", ExitRecords.javaCrashStem(0))
    }

    @Test
    fun retentionDeletesTheOldest() {
        val names =
            listOf("exit-20261217-120000-ANR.txt", "java-crash-20261201-080000.txt", "exit-20261210-090000-CRASH.txt")
        assertEquals(listOf("java-crash-20261201-080000.txt"), ExitRecords.toDelete(names, max = 2))
        assertEquals(emptyList<String>(), ExitRecords.toDelete(names, max = 3))
    }
}
