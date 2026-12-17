package fr.hexoria.volt.ev.telemetry

/**
 * Turns the exit records written by VoltDiagnostics (files/diagnostics/exit-*.txt, ExitRecords.format) into
 * [TelemetryTypes.APP_EXIT] fields. Java crashes are not read here: the crash handler sends them with their
 * breadcrumbs ([VoltTelemetry.crash]). Only the fields below leave the phone; the free-text `app`/`device` lines and
 * the process name do not.
 */
object ExitFiles {
    /** Reasons that are a crash of VoltNav itself (the others are memory pressure, system kills…). */
    private val CRASH_REASONS = setOf("CRASH_NATIVE", "ANR", "INITIALIZATION_FAILURE")

    /** Time in the file name `exit-YYYYMMDD-HHMMSS-REASON.txt` is only for ordering; the file carries the exact ms. */
    fun isExitFile(name: String): Boolean = name.startsWith("exit-") && name.endsWith(".txt")

    fun parse(text: String): Map<String, Any?>? {
        val lines = text.lineSequence().takeWhile { !it.startsWith("--- ") }.associate { line ->
            val i = line.indexOf(": ")
            if (i < 0) "" to "" else line.substring(0, i) to line.substring(i + 2)
        }
        val exitMs = TIME.find(lines["time"].orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val reason = lines["reason"].orEmpty().substringBefore(" (").ifEmpty { return null }
        val trace = text.substringAfter("\n--- ANR trace ---\n", "").take(TelemetryPolicy.MAX_LONG_STRING)
        return linkedMapOf(
            "exit_ms" to exitMs,
            "reason" to reason,
            "crash" to (reason in CRASH_REASONS),
            "status" to lines["status"]?.toIntOrNull(),
            "description" to lines["description"],
            "importance" to lines["importance"]?.substringBefore(" (")?.toIntOrNull(),
            "pss_kb" to PSS.find(lines["pss"].orEmpty())?.groupValues?.get(1)?.toLongOrNull(),
            "trace" to trace.ifEmpty { null },
            "tombstone" to text.contains("tombstone.pb"),
        )
    }

    private val TIME = Regex("""\((\d+)\)""")
    private val PSS = Regex("""^(\d+) kB""")
}
