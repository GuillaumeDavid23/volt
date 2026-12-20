package fr.hexoria.volt.ev.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameStatsAndExitFilesTest {
    @Test
    fun frameStatsPercentilesAndJank() {
        val s = FrameStats()
        assertNull(s.drain())
        repeat(90) { s.add(8_000_000L) }
        repeat(10) { s.add(40_000_000L) }
        val d = s.drain()!!
        assertEquals(100, d["frames"])
        assertEquals(10, d["janky"])
        assertEquals(8, d["p50_ms"])
        assertEquals(40, d["p95_ms"])
        assertEquals(40.0, d["max_ms"])
        assertNull("reset after drain", s.drain())
    }

    @Test
    fun parsesAnExitRecordWithoutFreeTextIdentity() {
        val text = """
            VoltNav process exit (local record, Android ApplicationExitInfo)
            time: 2026-12-17T18:53:12.000Z (1797447192000)
            reason: ANR (6)
            status: 0
            description: Input dispatching timed out
            importance: 100 (foreground)
            pss: 412000 kB, rss: 500000 kB
            process: fr.hexoria.volt.debug
            app: 2026.12.17-90 abcdef12
            device: samsung SM-S948B
            --- ANR trace ---
            "main" prio=5 tid=1 Blocked
        """.trimIndent()
        val f = ExitFiles.parse(text)!!
        assertEquals(1797447192000L, f["exit_ms"])
        assertEquals("ANR", f["reason"])
        assertEquals(true, f["crash"])
        assertEquals(100, f["importance"])
        assertEquals(412000L, f["pss_kb"])
        assertEquals("\"main\" prio=5 tid=1 Blocked", f["trace"])
        assertEquals(false, f.containsKey("device") || f.containsKey("process"))
        assertEquals(ExitFiles.TRACE_COMPLETE, f["trace_state"])
    }

    private fun nativeExit(traceLine: String?) = listOfNotNull(
        "VoltNav process exit (local record, Android ApplicationExitInfo)",
        "time: 2026-12-20T12:43:40.393Z (1797770620393)",
        "reason: CRASH_NATIVE (5)",
        "status: 6",
        traceLine,
        "native log and breadcrumbs: none for this process",
    ).joinToString("\n")

    @Test
    fun aNativeCrashNamesItsReportAndWhatTheTraceIs() {
        // 20/12: the exit said "trace: null" while the full tombstone was in the crash report sent 3 min later.
        val stem = "exit-20261220-124340-CRASH_NATIVE"
        val complete = ExitFiles.parse(
            nativeExit("trace: $stem.tombstone.pb (646142 bytes, complete)"),
            stem,
        )!!
        assertEquals(stem, complete["report"])
        assertEquals(ExitFiles.TRACE_COMPLETE, complete["trace_state"])
        assertEquals(true, complete["tombstone"])
        assertNull("the ANR text only", complete["trace"])
        val cut = ExitFiles.parse(
            nativeExit("trace: $stem.tombstone.pb (2097152 bytes, TRUNCATED at 2097152 bytes, may not decode)"),
            stem,
        )!!
        assertEquals(ExitFiles.TRACE_TRUNCATED, cut["trace_state"])
        assertEquals(ExitFiles.TRACE_MISSING, ExitFiles.parse(nativeExit(null), stem)!!["trace_state"])
    }

    @Test
    fun lowMemoryIsNotACrashAndGarbageIsIgnored() {
        val f = ExitFiles.parse("time: x (5)\nreason: LOW_MEMORY (3)\n")!!
        assertEquals(false, f["crash"])
        assertNull("no trace expected", f["trace_state"])
        assertNull(ExitFiles.parse("nothing here"))
    }
}
