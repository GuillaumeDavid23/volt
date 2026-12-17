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
    /** Process id, to match the exit with the native log and breadcrumbs of that process (0 = unknown). */
    val pid: Int = 0,
)

/**
 * What an exit means for the driver and for us. Only [CRASH] is a VoltNav bug; a [SYSTEM_KILL] is Android freeing
 * memory or stopping a background app, which is normal and is not shown as a crash.
 */
enum class ExitKind(val label: String) {
    CRASH("real crash of VoltNav"),
    SYSTEM_KILL("normal system kill (not a crash)"),
    NORMAL("normal exit (user, update, permission)"),
    OTHER("unknown"),
}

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

    const val REASON_SIGNALED = 2
    const val REASON_CRASH_NATIVE = 5
    const val REASON_ANR = 6

    private val CRASHES = setOf(4, 5, 6, 7)
    private val SYSTEM_KILLS = setOf(2, 3, 9, 12, 14)
    private val NORMAL_EXITS = setOf(1, 8, 10, 11, 15, 16)

    /** Exits the driver did not ask for: closing the app, an update or a permission change are left out. */
    private val ABNORMAL = setOf(0, 2, 3, 4, 5, 6, 7, 9, 12, 13, 14)

    /** Size kept from an ANR trace or a Java stack trace (text, all threads of an ANR fit). */
    const val MAX_TRACE_BYTES = 256 * 1024

    /**
     * Size kept from a native tombstone (protobuf). It used to be cut at 256 KB, and a cut protobuf may not decode at
     * all: 2 MB holds a whole tombstone in practice (all threads, maps and the last logcat lines).
     */
    const val MAX_TOMBSTONE_BYTES = 2 * 1024 * 1024

    /** At most this many incident files are kept; the oldest go first. */
    const val MAX_FILES = 30

    fun reasonName(reason: Int): String = REASON_NAMES[reason] ?: "REASON_$reason"

    fun isAbnormal(reason: Int): Boolean = reason in ABNORMAL

    /**
     * Crash or normal system kill. SIGNALED is a kill by a signal from outside (Android's low-memory killer, the
     * system stopping a background app: status 9 = SIGKILL); a crash by a signal of VoltNav itself is CRASH_NATIVE.
     */
    fun kind(reason: Int): ExitKind = when (reason) {
        in CRASHES -> ExitKind.CRASH
        in SYSTEM_KILLS -> ExitKind.SYSTEM_KILL
        in NORMAL_EXITS -> ExitKind.NORMAL
        else -> ExitKind.OTHER
    }

    /** Most bytes read from the trace of this exit. */
    fun maxTraceBytes(reason: Int): Int = if (reason == REASON_CRASH_NATIVE) MAX_TOMBSTONE_BYTES else MAX_TRACE_BYTES

    /** Line written under an exit record for its tombstone; [truncated] when the trace was longer than the limit. */
    fun tombstoneNote(fileName: String, size: Int, truncated: Boolean): String = "trace: $fileName ($size bytes, " +
        (if (truncated) "TRUNCATED at $MAX_TOMBSTONE_BYTES bytes, may not decode" else "complete") + ")"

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
        appendLine("class: ${kind(record.reason).name} (${kind(record.reason).label})")
        appendLine("status: ${record.subReasonOrStatus}")
        appendLine("description: ${record.description.orEmpty()}")
        appendLine("importance: ${record.importance} (${importanceName(record.importance)})")
        appendLine("pss: ${record.pssKb} kB, rss: ${record.rssKb} kB")
        appendLine("process: ${record.processName.orEmpty()}")
        if (record.pid != 0) appendLine("pid: ${record.pid}")
        // Android keeps the exit history across updates: the first start of a new APK records the exits of the
        // old one. The crashed build is named by the tombstone build ID or the attached breadcrumbs, not this line.
        appendLine("recorded by: $appVersion (the exited process may be an older APK)")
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
