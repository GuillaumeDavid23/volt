package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Outcome
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashReportsAndJournalTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @After
    fun tearDown() = VoltTelemetry.stop()

    private fun incidentDir(): File = tmp.newFolder().apply {
        File(this, "exit-20261217-171102-CRASH_NATIVE.txt")
            .writeText(
                "VoltNav process exit\ntime: 2026-12-17T17:11:02.123Z (1797527462123)\nreason: CRASH_NATIVE (5)\n",
            )
        File(this, "exit-20261217-171102-CRASH_NATIVE.tombstone.pb").writeBytes(byteArrayOf(8, 1))
        File(this, "exit-20261217-171102-CRASH_NATIVE.native.log").writeText("W OMcore surface lost\n")
        File(this, "exit-20261217-171102-CRASH_NATIVE.breadcrumbs.log").writeText("pid: 1234\ngraphics: vulkan\n")
        File(this, "exit-20261217-180000-LOW_MEMORY.txt").writeText("time: x (1797531000000)\nreason: LOW_MEMORY (3)\n")
        File(this, "java-crash-20261217-190000.txt").writeText("VoltNav Java crash\ntime: x (1797534600000)\n")
        File(this, "notes.txt").writeText("not an incident")
    }

    @Test
    fun listsIncidentsWithTheirTombstoneAndKind() {
        val all = CrashReportFiles.list(incidentDir())
        assertEquals(
            listOf(
                "exit-20261217-171102-CRASH_NATIVE",
                "exit-20261217-180000-LOW_MEMORY",
                "java-crash-20261217-190000",
            ),
            all.map { it.stem },
        )
        assertEquals(listOf("CRASH_NATIVE", "LOW_MEMORY", "JAVA_CRASH"), all.map { it.kind })
        assertTrue(all[0].tombstone!!.name.endsWith(".tombstone.pb"))
        assertNull(all[1].tombstone)
        assertTrue(all[0].nativeLog!!.name.endsWith(".native.log") && all[0].breadcrumbs != null)
        assertNull(all[1].nativeLog)
        assertEquals(1797527462123L, CrashReportFiles.exitMs(all[0].text.readText()))
    }

    @Test
    fun incidentsFromBeforeTheConsentLeaveOnlyWhenTheDriverAsks() {
        val all = CrashReportFiles.list(incidentDir())
        val time = { i: CrashReportFiles.Incident -> CrashReportFiles.exitMs(i.text.readText()) }
        val consent = 1797531000000L // 18:10, after the 17:11 crash
        val auto = CrashReportFiles.pending(all, emptySet(), consent, includeOlder = false, readTime = time)
        assertEquals(listOf("LOW_MEMORY", "JAVA_CRASH"), auto.map { it.kind })
        val asked = CrashReportFiles.pending(all, setOf(all[2].stem), consent, includeOlder = true, readTime = time)
        assertEquals(listOf("CRASH_NATIVE", "LOW_MEMORY"), asked.map { it.kind })
    }

    @Test
    fun bodyCarriesTheRecordAndTheTombstone() {
        val i = CrashReportFiles.list(incidentDir())[0]
        val body = CrashReportFiles.body(
            i,
            i.text.readText(),
            "H4sI",
            "sid-1",
            "2026.12.17-128",
            30505189,
            "39e88c3f",
            null,
        )
        assertTrue(body, body.startsWith("{\"schema\":1,\"reports\":[{\"id\":\"exit-20261217-171102-CRASH_NATIVE\""))
        assertTrue(body, body.contains("\"exit_ms\":1797527462123") && body.contains("\"tombstone_gz_b64\":\"H4sI\""))
        assertTrue(body, body.contains("\"kind\":\"CRASH_NATIVE\"") && body.contains("\"version_code\":30505189"))
        assertTrue(body, body.contains("\"native_log\":\"W OMcore surface lost\\n\""))
        assertTrue(body, body.contains("\"app_breadcrumbs\":\"pid: 1234\\ngraphics: vulkan\\n\""))
    }

    @Test
    fun journalIsAttachedOnlyToTheExitItPreceded() {
        val journal = "1000 gps speed_mps=20\n500000 route_recalc reason=off_route"
        assertEquals(journal, CrashReportFiles.journalFor(520_000L, journal))
        assertNull(CrashReportFiles.journalFor(500_000L + CrashReportFiles.JOURNAL_WINDOW_MS + 1, journal))
        assertNull(CrashReportFiles.journalFor(400_000L, journal)) // the exit happened before these records
        assertNull(CrashReportFiles.journalFor(null, journal))
    }

    @Test
    fun journalOfTheLastRecordsSurvivesAProcessDeathButNotACleanStop() {
        val clock = java.util.concurrent.atomic.AtomicLong(1_000_000L)
        val journal = File(tmp.newFolder(), "breadcrumbs.txt")
        val q = PersistentQueue(tmp.newFolder())
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "s1", emptyMap(), journal, clock = clock::get)
        VoltTelemetry.emit(TelemetryTypes.ROUTE_RECALC, mapOf("reason" to "off_route"))
        // The writer saves the journal at its next flush (every 2 s); allow for a slow, loaded test machine.
        val deadline = System.currentTimeMillis() + 15_000
        while (!(journal.exists() && journal.readText().contains("route_recalc")) &&
            System.currentTimeMillis() < deadline
        ) {
            // Inside the loop: the writer thread may only start reading the clock now.
            clock.addAndGet(3_000)
            Thread.sleep(200)
        }
        assertTrue(journal.exists() && journal.readText().contains("route_recalc"))
        // The process dies here (no stop): the next session finds the journal.
        val saved = journal.readText()
        VoltTelemetry.stop()
        assertFalse("a clean stop leaves no journal", journal.exists())
        journal.writeText(saved)
        VoltTelemetry.start(q, TelemetryConsent(enabled = true), "s2", emptyMap(), journal, clock = clock::get)
        assertTrue(VoltTelemetry.previousBreadcrumbs!!.contains("route_recalc reason=off_route"))
        assertFalse(journal.exists())
    }

    @Test
    fun noRequestLeavesOnceTelemetryIsTurnedOff() {
        val q = PersistentQueue(tmp.newFolder(), segmentRecords = 1)
        repeat(3) { q.append("{\"id\":\"s:$it\"}") }
        q.roll()
        var allowed = true
        var sent = 0
        val up = TelemetryUploader(q, {
            sent++
            allowed = false // the driver turns telemetry off while the first request is in flight
            SendResult.OK
        }, { 0L }, { allowed })
        assertEquals(Outcome.IDLE, up.runOnce())
        assertEquals(1, sent)
        assertEquals(2, q.closedSegments().size)
    }
}
