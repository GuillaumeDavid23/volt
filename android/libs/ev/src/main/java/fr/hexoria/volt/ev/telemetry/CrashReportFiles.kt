package fr.hexoria.volt.ev.telemetry

import java.io.File

/**
 * The incident files of VoltDiagnostics (files/diagnostics/) as crash reports for the test telemetry server
 * (POST /v1/crash-reports, docs/volt/TEST_TELEMETRY.md §5): the exit record text, and for a native crash the tombstone
 * Android gave (protobuf), sent whole so the server can symbolize it with the exact build.
 *
 * Sent only with the crash-report consent, which is separate from the telemetry consent because a tombstone holds the
 * last log lines of the app. Reports from before the consent leave the phone only when the driver asks
 * ("send the crash reports already on the phone").
 */
object CrashReportFiles {
    /**
     * One incident: `exit-20261217-171102-CRASH_NATIVE` (+ `.tombstone.pb`, `.native.log`, `.breadcrumbs.log`) or
     * `java-crash-20261217-171102`. [nativeLog]: last native WARNING+ lines written before the abort;
     * [breadcrumbs]: VoltDiagnostics breadcrumbs (graphics API, surfaces, lifecycle, memory trims).
     */
    data class Incident(
        val stem: String,
        val text: File,
        val tombstone: File?,
        val nativeLog: File? = null,
        val breadcrumbs: File? = null,
    ) {
        val kind: String get() = kindOf(stem)
    }

    private val STEM = Regex("""^(exit|java-crash)-\d{8}-\d{6}(-[A-Z0-9_]{1,40})?$""")
    private val TIME = Regex("""^time: .*\((\d+)\)$""", RegexOption.MULTILINE)

    /** Largest tombstone sent; VoltDiagnostics keeps at most ExitRecords.MAX_TRACE_BYTES anyway. */
    const val MAX_TOMBSTONE_BYTES = 2 * 1024 * 1024
    const val MAX_TEXT_CHARS = 256 * 1024

    /** Each side text (native log, breadcrumbs): its last characters only. */
    const val MAX_SIDE_CHARS = 64 * 1024

    /** Last [MAX_SIDE_CHARS] of [f], or null if absent or unreadable. */
    fun tail(f: File?): String? = try {
        f?.takeIf { it.isFile }?.readText()?.takeLast(MAX_SIDE_CHARS)?.ifEmpty { null }
    } catch (_: java.io.IOException) {
        null
    }

    fun isReport(stem: String): Boolean = STEM.matches(stem)

    /** Incidents in [dir], oldest first. */
    fun list(dir: File): List<Incident> {
        val names = dir.list()?.toSet().orEmpty()
        return names.filter { it.endsWith(".txt") && isReport(it.removeSuffix(".txt")) }
            .sorted()
            .map { name ->
                val stem = name.removeSuffix(".txt")
                fun companion(suffix: String) = File(dir, stem + suffix).takeIf { stem + suffix in names }
                Incident(
                    stem,
                    File(dir, name),
                    companion(".tombstone.pb"),
                    companion(".native.log"),
                    companion(".breadcrumbs.log"),
                )
            }
    }

    fun kindOf(stem: String): String = if (stem.startsWith("java-crash")) {
        "JAVA_CRASH"
    } else {
        stem.split('-').drop(3).joinToString("-").ifEmpty {
            "EXIT"
        }
    }

    /** Exit time written in the record (`time: … (1797541538145)`), or null. */
    fun exitMs(text: String): Long? = TIME.find(text)?.groupValues?.get(1)?.toLongOrNull()

    /** Which incidents to send: not sent yet, and after the consent unless [includeOlder] (the driver asked). */
    fun pending(
        all: List<Incident>,
        sent: Set<String>,
        consentSinceMs: Long,
        includeOlder: Boolean,
        readTime: (Incident) -> Long?,
    ) = all.filter { it.stem !in sent && (includeOlder || (readTime(it) ?: 0L) >= consentSinceMs) }

    /**
     * The journal of the previous session ([VoltTelemetry.previousBreadcrumbs]) if it belongs to the incident at
     * [exitMs]: its last record is at most [JOURNAL_WINDOW_MS] before the exit. Otherwise null.
     */
    fun journalFor(exitMs: Long?, journal: String?): String? {
        if (exitMs == null || journal.isNullOrEmpty()) return null
        val last = journal.lineSequence().lastOrNull { it.isNotBlank() }?.substringBefore(' ')?.toLongOrNull()
            ?: return null
        return journal.takeIf { last <= exitMs + CLOCK_SLACK_MS && exitMs - last <= JOURNAL_WINDOW_MS }
    }

    const val JOURNAL_WINDOW_MS = 10 * 60_000L
    private const val CLOCK_SLACK_MS = 5_000L

    /** Request body for one report. [tombstoneGzBase64] is the gzip of the .pb file, Base64 encoded by the caller. */
    @Suppress("LongParameterList")
    fun body(
        incident: Incident,
        text: String,
        tombstoneGzBase64: String?,
        sessionId: String?,
        appVersion: String,
        versionCode: Int,
        commit: String,
        breadcrumbs: String?,
    ): String = Json.write(
        linkedMapOf(
            "schema" to TelemetryUploader.SCHEMA,
            "reports" to listOf(
                linkedMapOf(
                    "id" to incident.stem,
                    "sid" to sessionId?.ifEmpty { null },
                    "exit_ms" to exitMs(text),
                    "kind" to incident.kind,
                    "app_version" to appVersion,
                    "version_code" to versionCode,
                    "commit" to commit,
                    "exit_text" to text.take(MAX_TEXT_CHARS),
                    "tombstone_gz_b64" to tombstoneGzBase64,
                    "breadcrumbs" to breadcrumbs,
                    "native_log" to tail(incident.nativeLog),
                    "app_breadcrumbs" to tail(incident.breadcrumbs),
                ),
            ),
        ),
    )
}
