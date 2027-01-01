package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Companion.MAX_BACKOFF_MS
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Companion.MIN_BACKOFF_MS
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult

/**
 * Sends the waiting crash reports, one request each. One the server will never accept is given up, so that it holds
 * nothing back; after any other failure the next automatic try waits longer and longer.
 */
class CrashReportSender(private val clock: () -> Long = System::currentTimeMillis) {
    /** What became of one report, and whether its trace went with it. */
    data class Reply(val result: SendResult, val traced: Boolean)

    private var failures = 0
    private var nextTryMs = 0L

    /** An automatic round may start now. */
    fun ready(): Boolean = clock() >= nextTryMs

    /**
     * [allowed] is asked before each request. [send]: null when the file can no longer be read. [settle] is told of
     * each report that must not be sent again, received or refused for good.
     */
    fun run(
        pending: List<CrashReportFiles.Incident>,
        allowed: () -> Boolean,
        send: (CrashReportFiles.Incident) -> Reply?,
        settle: (CrashReportFiles.Incident) -> Unit,
    ): CrashSendOutcome {
        var received = 0
        var withoutTrace = 0
        for (incident in pending.asSequence().takeWhile { allowed() }) {
            val reply = send(incident)
            when (reply?.result) {
                null -> Unit

                SendResult.OK -> {
                    received++
                    if (CrashSendOutcome.expectsTrace(incident) && !reply.traced) withoutTrace++
                    settle(incident)
                }

                SendResult.REJECTED -> settle(incident)

                SendResult.RETRY, SendResult.AUTH_FAILED -> {
                    nextTryMs = clock() + (MIN_BACKOFF_MS shl minOf(failures++, SHIFT_CAP)).coerceAtMost(MAX_BACKOFF_MS)
                    return CrashSendOutcome(received, withoutTrace, failed = true)
                }
            }
        }
        failures = 0
        return CrashSendOutcome(received, withoutTrace, failed = false)
    }

    private companion object {
        const val SHIFT_CAP = 10
    }
}
