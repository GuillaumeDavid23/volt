package fr.hexoria.volt.ev.diagnostics

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NativeDiagnosticsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    // 2026-12-17T17:11:33Z, the Alpha 4 native crash.
    private val t0 = 1_797_527_493_000L

    @Test
    fun ringKeepsWarningsAndErrorsOnly() {
        val dir = tmp.newFolder()
        val ring = NativeLogRing(dir, clock = { t0 })
        ring.append(4, "main", "info is dropped")
        ring.append(5, "Render", "a warning")
        ring.append(6, "Routing", "Can't find path\nsecond line")
        ring.close()
        val text = ring.current.readText()
        assertFalse(text.contains("info is dropped"))
        assertTrue(text, text.contains("2026-12-17T17:11:33.000Z W (Render) a warning\n"))
        assertTrue(text, text.contains("E (Routing) Can't find path second line\n"))
        assertEquals(0, ring.failures)
    }

    @Test
    fun ringIsBoundedAndRotates() {
        val dir = tmp.newFolder()
        val ring = NativeLogRing(dir, maxBytes = 1000, clock = { t0 })
        repeat(200) { ring.append(5, "t", "line $it " + "x".repeat(40)) }
        ring.close()
        assertTrue(ring.current.length() <= 1000)
        assertTrue(ring.previous.length() <= 1000)
        assertEquals(2, ring.files().size)
        // The newest line is in the current file, the oldest ones are gone.
        assertTrue(ring.current.readText().contains("line 199 "))
        assertFalse((ring.previous.readText() + ring.current.readText()).contains("line 0 "))
    }

    @Test
    fun longLinesAreCut() {
        val dir = tmp.newFolder()
        val ring = NativeLogRing(dir, clock = { t0 })
        ring.append(6, "t", "y".repeat(5000))
        ring.close()
        assertTrue(ring.current.length() < NativeLogRing.MAX_LINE_CHARS + 100)
    }

    @Test
    fun redactionCoarsensCoordinates() {
        assertEquals(
            "Can't find path from (48.85, 2.35) to (45.76, 4.83)",
            LogRedaction.redact("Can't find path from (48.856614, 2.3522219) to (45.764043, 4.835659)"),
        )
        assertEquals(
            "EGL error : EGL_BAD_SURFACE 0x300D, 12 ms, 1.5",
            LogRedaction.redact("EGL error : EGL_BAD_SURFACE 0x300D, 12 ms, 1.5"),
        )
        assertEquals("-0.12", LogRedaction.redact("-0.123456"))
    }

    @Test
    fun breadcrumbsKeepStatesAndLastEvents() {
        val dir = tmp.newFolder()
        val file = File(dir, DiagnosticFiles.BREADCRUMBS)
        val crumbs = Breadcrumbs(file, Breadcrumbs.header(4242, t0, "v", "d"), maxEvents = 3, clock = { t0 })
        crumbs.state("graphics", "Vulkan")
        crumbs.state("graphics", "Vulkan") // unchanged: no new event
        crumbs.state("surface.Car", "attached 1920x720")
        crumbs.event("AA surface destroyed")
        crumbs.event("trim memory 15 (RUNNING_CRITICAL)")
        val text = file.readText()
        assertEquals(4242, DiagnosticFiles.pidOf(text))
        assertTrue(text, text.contains("  graphics: Vulkan\n"))
        assertTrue(text, text.contains("  surface.Car: attached 1920x720\n"))
        assertTrue(text, text.contains("last 3 events"))
        assertFalse(text, text.contains("graphics = Vulkan"))
        assertTrue(text, text.contains("17:11:33.000 trim memory 15"))
        assertFalse(File(dir, DiagnosticFiles.BREADCRUMBS + ".tmp").exists())
    }

    @Test
    fun previousSessionIsAttachedToItsExitOnly() {
        val dir = tmp.newFolder()
        Breadcrumbs(
            File(dir, DiagnosticFiles.BREADCRUMBS),
            Breadcrumbs.header(77, t0, "v", "d"),
        ).event("render pause Car")
        val ring = NativeLogRing(dir, maxBytes = 200, clock = { t0 })
        repeat(5) { ring.append(5, "t", "warning $it") }
        ring.append(6, "Render", "EGL error : EGL_BAD_SURFACE")
        ring.close()

        DiagnosticFiles.startSession(dir)
        assertFalse(File(dir, DiagnosticFiles.BREADCRUMBS).exists())
        assertTrue(File(dir, DiagnosticFiles.BREADCRUMBS_PREV).exists())

        assertEquals(emptyList<String>(), DiagnosticFiles.attachPrevious(dir, "exit-x", pid = 78))
        assertEquals(emptyList<String>(), DiagnosticFiles.attachPrevious(dir, "exit-x", pid = 0))
        val written = DiagnosticFiles.attachPrevious(dir, "exit-20261217-171133-CRASH_NATIVE", pid = 77)
        assertEquals(2, written.size)
        val native = File(dir, "exit-20261217-171133-CRASH_NATIVE.native.log").readText()
        assertTrue(native, native.trimEnd().endsWith("E (Render) EGL error : EGL_BAD_SURFACE"))
    }

    @Test
    fun pidNeedsTheHeader() {
        assertNull(DiagnosticFiles.pidOf("nothing\nhere"))
        assertEquals(12, DiagnosticFiles.pidOf("title\npid: 12\n"))
    }

    @Test
    fun companionsFollowTheirRecord() {
        assertEquals(
            listOf("exit-a.tombstone.pb", "exit-a.native.log", "exit-a.breadcrumbs.log"),
            DiagnosticFiles.companionsOf(listOf("exit-a.txt")),
        )
    }

    @Test
    fun summarySeparatesCrashesFromSystemKills() {
        fun record(reason: Int, importance: Int, status: Int) = ExitRecords.format(
            ExitRecord(t0, reason, status, null, importance, 0, 1, "p"),
            "v",
            "d",
        )
        val records = mapOf(
            "exit-20261217-171133-CRASH_NATIVE.txt" to record(5, 100, 6),
            "exit-20261217-180529-LOW_MEMORY.txt" to record(3, 400, 0),
            "exit-20261216-204811-SIGNALED.txt" to record(2, 400, 9),
            "java-crash-20261210-100000.txt" to "VoltNav Java crash",
        )
        val others = listOf("exit-20261217-171133-CRASH_NATIVE.tombstone.pb", "native-last.log")
        val text = DiagnosticFiles.summary(records, others, "VoltNav diagnostics")
        assertTrue(text, text.contains("REAL CRASH OF VOLTNAV: 2\n"))
        assertTrue(text, text.contains("exit-20261217-171133-CRASH_NATIVE status 6, foreground [+tombstone.pb]"))
        assertTrue(text, text.contains("normal system kill (not a crash): 2\n"))
        assertTrue(text, text.contains("exit-20261216-204811-SIGNALED status 9, background"))
        assertTrue(text, text.contains("native log of the running process: native-last.log"))
    }

    @Test
    fun zipHoldsSummaryAndFiles() {
        val dir = tmp.newFolder()
        val a = File(dir, "exit-a.txt").apply { writeText("A") }
        val b = File(dir, "exit-a.tombstone.pb").apply { writeBytes(ByteArray(3) { it.toByte() }) }
        val out = File(tmp.newFolder(), DiagnosticFiles.zipName(t0))
        DiagnosticFiles.zip(listOf(a, b, File(dir, "missing")), "S", out)
        assertEquals("voltnav-diagnostics-20261217-171133.zip", out.name)
        ZipFile(out).use { zip ->
            assertEquals(
                listOf("SUMMARY.txt", "exit-a.txt", "exit-a.tombstone.pb"),
                zip.entries().toList().map {
                    it.name
                },
            )
            assertEquals("S", zip.getInputStream(zip.getEntry("SUMMARY.txt")).readBytes().decodeToString())
        }
    }
}
