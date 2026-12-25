package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportSenderTest {
    private var now = 0L
    private val sender = CrashReportSender { now }
    private val waiting = listOf("a", "b", "c").map { CrashReportFiles.Incident(it, File(it), null) }.toMutableList()
    private val asked = mutableListOf<String>()

    private fun round(answer: (String) -> SendResult) = sender.run(
        waiting.toList(),
        allowed = { true },
        send = {
            asked += it.stem
            CrashReportSender.Reply(answer(it.stem), traced = false)
        },
        settle = { waiting -= it },
    )

    @Test
    fun aReportRefusedForGoodHoldsNothingBackAndIsNotSentAgain() {
        val outcome = round { if (it == "a") SendResult.REJECTED else SendResult.OK }
        assertEquals(CrashSendOutcome(2, 0, failed = false), outcome)
        assertEquals(listOf("a", "b", "c"), asked)
        assertEquals(emptyList<CrashReportFiles.Incident>(), waiting)
    }

    @Test
    fun afterAFailureTheNextTryWaitsLongerAndLonger() {
        assertTrue(sender.ready())
        for (wait in listOf(30_000L, 60_000L, 120_000L)) {
            assertTrue(round { SendResult.RETRY }.failed)
            now += wait - 1
            assertFalse(sender.ready())
            now++
            assertTrue(sender.ready())
        }
        assertEquals("one request a round", listOf("a", "a", "a"), asked)
        assertEquals("nothing is lost", 3, waiting.size)
        repeat(20) { round { SendResult.RETRY } }
        now += TelemetryUploader.MAX_BACKOFF_MS
        assertTrue(sender.ready())
        round { SendResult.OK }
        assertTrue(sender.ready())
    }

    @Test
    fun nothingLeavesOnceSharingStops() {
        sender.run(waiting, allowed = { false }, send = { error("sent") }, settle = { error("settled") })
    }
}
