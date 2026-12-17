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
    }

    @Test
    fun lowMemoryIsNotACrashAndGarbageIsIgnored() {
        val f = ExitFiles.parse("time: x (5)\nreason: LOW_MEMORY (3)\n")!!
        assertEquals(false, f["crash"])
        assertNull(ExitFiles.parse("nothing here"))
    }
}
