package fr.hexoria.volt.ev.telemetry

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashSendOutcomeTest {
    @Test
    fun statesFollowTheAcknowledgments() {
        assertEquals(CrashSendOutcome.State.NO_NEW_REPORT, CrashSendOutcome.NONE.state)
        assertEquals(CrashSendOutcome.State.RECEIVED, CrashSendOutcome(2, 0, false).state)
        assertEquals(CrashSendOutcome.State.RECEIVED_TRACE_MISSING, CrashSendOutcome(2, 1, false).state)
        // One refusal outweighs the reports received before it: never « all received ».
        assertEquals(CrashSendOutcome.State.RETRY_LATER, CrashSendOutcome(3, 0, true).state)
        assertEquals(CrashSendOutcome.State.RETRY_LATER, CrashSendOutcome(0, 0, true).state)
    }

    @Test
    fun savedAndReadBack() {
        val o = CrashSendOutcome(3, 1, true)
        assertEquals(o, CrashSendOutcome.decode(o.encode()))
        assertNull(CrashSendOutcome.decode(""))
        assertNull(CrashSendOutcome.decode("x;1;0"))
    }

    @Test
    fun onlyNativeCrashesExpectATrace() {
        val native = CrashReportFiles.Incident("exit-20261220-124340-CRASH_NATIVE", File("a.txt"), null)
        val anr = CrashReportFiles.Incident("exit-20261220-124340-ANR", File("a.txt"), null)
        val java = CrashReportFiles.Incident("java-crash-20261220-124340", File("a.txt"), null)
        assertTrue(CrashSendOutcome.expectsTrace(native))
        assertFalse(CrashSendOutcome.expectsTrace(anr))
        assertFalse(CrashSendOutcome.expectsTrace(java))
    }
}
