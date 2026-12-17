package fr.hexoria.volt.ev.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * One process exit as Android reports it (ApplicationExitInfo, API 30+), copied without the android types so the
 * filtering and the file format are tested on the JVM. Local only: nothing here is sent anywhere.
 */
data class ExitRecord(
    val timestampMs: Long,
    val reason: Int,
    val subReasonOrStatus: Int,
    val description: String?,
    val importance: Int,
    val pssKb: Long,
    val rssKb: Long,
    val processName: String?,
)

/** Which exits are kept and how they are written in files/diagnostics/. */
object ExitRecords {
    /** Values of ApplicationExitInfo.REASON_*, stable since API 30. */
    private val REASON_NAMES = mapOf(
        0 to "UNKNOWN",
        1 to "EXIT_SELF",
        2 to "SIGNALED",
        3 to "LOW_MEMORY",
        4 to "CRASH",
        5 to "CRASH_NATIVE",
        6 to "ANR",
        7 to "INITIALIZATION_FAILURE",
        8 to "PERMISSION_CHANGE",
        9 to "EXCESSIVE_RESOURCE_USAGE",
        10 to "USER_REQUESTED",
        11 to "USER_STOPPED",
        12 to "DEPENDENCY_DIED",
        13 to "OTHER",
        14 to "FREEZER",
        15 to "PACKAGE_STATE_CHANGE",
        16 to "PACKAGE_UPDATED",
    )

    const val REASON_CRASH_NATIVE = 5
    const val REASON_ANR = 6

    /** Exits the driver did not ask for: closing the app, an update or a permission change are left out. */
    private val ABNORMAL = setOf(0, 2, 3, 4, 5, 6, 7, 9, 12, 13, 14)

    /** Size kept from an ANR or native-crash trace: enough for the main thread and the crashing frames. */
    const val MAX_TRACE_BYTES = 256 * 1024

    /** At most this many incident files are kept; the oldest go first. */
    const val MAX_FILES = 30

    fun reasonName(reason: Int): String = REASON_NAMES[reason] ?: "REASON_$reason"

    fun isAbnormal(reason: Int): Boolean = reason in ABNORMAL

    /** Whether Android may hold a trace for this exit (ANR text, native tombstone). */
    fun hasTrace(reason: Int): Boolean = reason == REASON_ANR || reason == REASON_CRASH_NATIVE

    /**
     * Exits not recorded yet, oldest first. Android keeps the history across app updates, so the first start of a
     * new version records everything still available ([lastRecordedMs] = 0); later starts only what is newer.
     */
    fun toRecord(history: List<ExitRecord>, lastRecordedMs: Long): List<ExitRecord> =
        history.filter { it.timestampMs > lastRecordedMs && isAbnormal(it.reason) }.sortedBy { it.timestampMs }

    /** New watermark: the newest exit seen, recorded or not, so a normal exit is not looked at again. */
    fun watermark(history: List<ExitRecord>, lastRecordedMs: Long): Long =
        maxOf(lastRecordedMs, history.maxOfOrNull { it.timestampMs } ?: 0L)

    /** File name stem, sortable by time: `exit-20261217-185312-CRASH_NATIVE`. */
    fun fileStem(record: ExitRecord): String = "exit-${stamp(record.timestampMs)}-${reasonName(record.reason)}"

    fun format(record: ExitRecord, appVersion: String, device: String): String = buildString {
        appendLine("VoltNav process exit (local record, Android ApplicationExitInfo)")
        appendLine("time: ${iso(record.timestampMs)} (${record.timestampMs})")
        appendLine("reason: ${reasonName(record.reason)} (${record.reason})")
        appendLine("status: ${record.subReasonOrStatus}")
        appendLine("description: ${record.description.orEmpty()}")
        appendLine("importance: ${record.importance} (${importanceName(record.importance)})")
        appendLine("pss: ${record.pssKb} kB, rss: ${record.rssKb} kB")
        appendLine("process: ${record.processName.orEmpty()}")
        appendLine("app: $appVersion")
        appendLine("device: $device")
    }

    /** A Java exception caught by the app's uncaught-exception handler, before Android kills the process. */
    fun formatJavaCrash(timeMs: Long, thread: String, stackTrace: String, appVersion: String, device: String): String =
        buildString {
            appendLine("VoltNav Java crash (local record, uncaught exception)")
            appendLine("time: ${iso(timeMs)} ($timeMs)")
            appendLine("thread: $thread")
            appendLine("app: $appVersion")
            appendLine("device: $device")
            appendLine()
            append(truncate(stackTrace, MAX_TRACE_BYTES))
        }

    fun javaCrashStem(timeMs: Long): String = "java-crash-${stamp(timeMs)}"

    /** Names to delete so that at most [max] incident files remain, oldest by the time stamp in the name. */
    fun toDelete(names: List<String>, max: Int = MAX_FILES): List<String> =
        names.sortedBy { STAMP.find(it)?.value ?: "" }.let { it.take((it.size - max).coerceAtLeast(0)) }

    private val STAMP = Regex("""\d{8}-\d{6}""")

    fun truncate(text: String, maxChars: Int): String =
        if (text.length <= maxChars) text else text.take(maxChars) + "\n[… truncated, ${text.length} chars]"

    /** ActivityManager.RunningAppProcessInfo.IMPORTANCE_* (100 = in front of the user, 125 = foreground service). */
    private fun importanceName(importance: Int): String = when {
        importance <= IMPORTANCE_FOREGROUND -> "foreground"
        importance <= IMPORTANCE_FOREGROUND_SERVICE -> "foreground service"
        importance <= IMPORTANCE_VISIBLE -> "visible"
        importance <= IMPORTANCE_PERCEPTIBLE -> "perceptible"
        else -> "background"
    }

    private const val IMPORTANCE_FOREGROUND = 100
    private const val IMPORTANCE_FOREGROUND_SERVICE = 125
    private const val IMPORTANCE_VISIBLE = 200
    private const val IMPORTANCE_PERCEPTIBLE = 230

    private fun stamp(ms: Long): String = utcFormat("yyyyMMdd-HHmmss").format(Date(ms))

    private fun iso(ms: Long): String = utcFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").format(Date(ms))

    private fun utcFormat(pattern: String) =
        SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
}
