package fr.hexoria.volt.ev.telemetry

/**
 * What one round of crash report sending proved, for the telemetry screen. A report counts as received only on the
 * server's acknowledgment (HTTP 2xx); a native crash whose trace was not attached (missing or too large) is received
 * without its trace and says so. Never « all received » without an acknowledgment for each report.
 */
data class CrashSendOutcome(val received: Int, val receivedWithoutTrace: Int, val failed: Boolean) {
    enum class State {
        /** Nothing was waiting: no new report. */
        NO_NEW_REPORT,

        /** Every report sent was acknowledged, with its trace when one was expected. */
        RECEIVED,

        /** Acknowledged, but at least one native crash went without its trace. */
        RECEIVED_TRACE_MISSING,

        /** A report was refused or the network failed: it stays on the phone and is sent again later. */
        RETRY_LATER,
    }

    val state: State
        get() = when {
            failed -> State.RETRY_LATER
            received == 0 -> State.NO_NEW_REPORT
            receivedWithoutTrace > 0 -> State.RECEIVED_TRACE_MISSING
            else -> State.RECEIVED
        }

    /** Stored as « received;withoutTrace;failed ». */
    fun encode(): String = "$received;$receivedWithoutTrace;${if (failed) 1 else 0}"

    companion object {
        val NONE = CrashSendOutcome(0, 0, false)

        fun decode(text: String?): CrashSendOutcome? {
            val f = text?.split(';') ?: return null
            if (f.size != 3) return null
            val received = f[0].toIntOrNull() ?: return null
            val without = f[1].toIntOrNull() ?: return null
            return CrashSendOutcome(received, without, f[2] == "1")
        }

        /** Whether [incident] is a native crash, the only kind expected to carry a trace (tombstone). */
        fun expectsTrace(incident: CrashReportFiles.Incident): Boolean = incident.kind == "CRASH_NATIVE"
    }
}
