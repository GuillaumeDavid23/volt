package fr.hexoria.volt.app.diagnostics

import app.organicmaps.sdk.util.log.DiagnosticSink
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.diagnostics.DiagnosticFiles
import java.io.File
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The path a native LOG(LERROR) takes before a Debug abort (logging.cpp → Logger.log with a null tag) must leave the
 * line in files/diagnostics/native-last.log, and the share must zip it with the breadcrumbs and a summary.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltDiagnosticsTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() = VoltDiagnostics.resetForTest()

    /** Logger.log is private: JNI calls it, so does this test. */
    private fun nativeLog(priority: Int, message: String) {
        val log = Logger::class.java.getDeclaredMethod(
            "log",
            Int::class.javaPrimitiveType,
            String::class.java,
            String::class.java,
            Throwable::class.java,
        )
        log.isAccessible = true
        log.invoke(null, priority, null, message, null)
    }

    @Test
    fun nativeErrorsAndLifecycleAreKeptAndShared() {
        VoltDiagnostics.resetForTest()
        VoltDiagnostics.install(app)
        val dir = VoltDiagnostics.dir(app)

        nativeLog(4, "info line is not kept")
        nativeLog(6, "SrcPoint : androidoglcontext.cpp:92. EGL error : EGL_BAD_SURFACE at 48.856614")
        DiagnosticSink.state("graphics", "Vulkan")
        DiagnosticSink.event("AA surface destroyed")

        val native = File(dir, "native-last.log").readText()
        assertTrue(native, native.contains("E ("))
        assertTrue(native, native.contains("EGL error : EGL_BAD_SURFACE at 48.85\n"))
        assertFalse(native.contains("info line"))
        val crumbs = File(dir, DiagnosticFiles.BREADCRUMBS).readText()
        assertTrue(crumbs, crumbs.contains("graphics: Vulkan"))
        assertTrue(crumbs, crumbs.contains("AA surface destroyed"))
        assertEquals(android.os.Process.myPid(), DiagnosticFiles.pidOf(crumbs))

        File(dir, "exit-20261217-171133-CRASH_NATIVE.txt").writeText("reason: CRASH_NATIVE (5)\nstatus: 6\n")
        val zip = VoltDiagnostics.zipForTest(app)
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }
            assertTrue(names.toString(), names.containsAll(listOf("SUMMARY.txt", "native-last.log", "breadcrumbs.log")))
            val summary = z.getInputStream(z.getEntry("SUMMARY.txt")).readBytes().decodeToString()
            assertTrue(summary, summary.contains("REAL CRASH OF VOLTNAV: 1"))
        }
    }

    @Test
    fun theNextStartSetsThePreviousProcessAside() {
        VoltDiagnostics.resetForTest()
        VoltDiagnostics.install(app)
        nativeLog(5, "first process warning")
        VoltDiagnostics.resetForTest()
        VoltDiagnostics.install(app)
        val dir = VoltDiagnostics.dir(app)
        assertTrue(File(dir, "native-prev.log").readText().contains("first process warning"))
        assertFalse(File(dir, "native-last.log").readText().contains("first process warning"))
        assertTrue(File(dir, DiagnosticFiles.BREADCRUMBS_PREV).isFile)
    }
}
