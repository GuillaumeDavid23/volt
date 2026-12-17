package fr.hexoria.volt.app.diagnostics

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.content.edit
import app.organicmaps.BuildConfig
import app.organicmaps.R
import app.organicmaps.sdk.util.log.DiagnosticSink
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.diagnostics.Breadcrumbs
import fr.hexoria.volt.ev.diagnostics.DiagnosticFiles
import fr.hexoria.volt.ev.diagnostics.ExitKind
import fr.hexoria.volt.ev.diagnostics.ExitRecord
import fr.hexoria.volt.ev.diagnostics.ExitRecords
import fr.hexoria.volt.ev.diagnostics.NativeLogRing
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Local crash diagnostics (Alpha 4): why the process ended last time, the stack trace of Java crashes, the native
 * tombstone, and for the next native abort its cause: the last native log lines (native-last.log, written before
 * a Debug LOG(LERROR) aborts) and the breadcrumbs (graphics API, surfaces, Android Auto, memory trims).
 * Files go to files/diagnostics/ and leave the phone only when the driver shares them from the settings.
 * Nothing is sent anywhere automatically. See docs/volt/reviews/ALPHA4_GLOBAL_REVIEW.md §1 bis.
 */
object VoltDiagnostics {
    private const val TAG = "VoltDiagnostics"
    private const val DIR = "diagnostics"
    private const val PREFS = "volt_diagnostics"
    private const val KEY_LAST_EXIT_MS = "last_exit_ms"

    private const val SHARE_DIR = "diagnostics-share"

    @Volatile
    private var installed = false

    private var nativeLog: NativeLogRing? = null

    fun dir(context: Context): File = File(context.filesDir, DIR)

    /** From Application.onCreate: crash handler now, exit history on a background thread. No native call. */
    @JvmStatic
    fun install(context: Context) {
        val app = context.applicationContext
        if (installed) return
        installed = true
        installBreadcrumbs(app)
        installCrashHandler(app)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Thread({ recordExitHistory(app) }, "VoltExitHistory").start()
        }
    }

    /** Before the core is loaded: the previous process's files are set aside, then this process's ones start. */
    @Suppress("TooGenericExceptionCaught")
    private fun installBreadcrumbs(app: Context) {
        try {
            val dir = dir(app).apply { mkdirs() }
            DiagnosticFiles.startSession(dir)
            val now = System.currentTimeMillis()
            val ring = NativeLogRing(dir)
            ring.mark("process ${Process.myPid()} started, ${appVersion()}")
            val crumbs = Breadcrumbs(
                File(dir, DiagnosticFiles.BREADCRUMBS),
                Breadcrumbs.header(Process.myPid(), now, appVersion(), device()),
            )
            crumbs.state("display", "Device")
            nativeLog = ring
            DiagnosticSink.setReceiver(Receiver(ring, crumbs))
            app.registerComponentCallbacks(TrimCallbacks(crumbs))
        } catch (t: RuntimeException) {
            Log.e(TAG, "Cannot start the breadcrumbs", t)
        }
    }

    /** Never throws into the native logging path: a failed write is counted by the ring and dropped. */
    private class Receiver(private val ring: NativeLogRing, private val crumbs: Breadcrumbs) :
        DiagnosticSink.Receiver {
        override fun onNativeLog(priority: Int, thread: String, message: String) =
            ring.append(priority, thread, message)

        override fun onEvent(event: String) = crumbs.event(event)

        override fun onState(key: String, value: String) = crumbs.state(key, value)
    }

    private class TrimCallbacks(private val crumbs: Breadcrumbs) : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = crumbs.event("trim memory $level (${trimName(level)})")

        override fun onConfigurationChanged(newConfig: Configuration) {
            val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            crumbs.state("ui.night", night.toString())
        }

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = crumbs.event("low memory")
    }

    @Suppress("MagicNumber")
    private fun trimName(level: Int) = when (level) {
        5 -> "RUNNING_MODERATE"
        10 -> "RUNNING_LOW"
        15 -> "RUNNING_CRITICAL"
        20 -> "UI_HIDDEN"
        40 -> "BACKGROUND"
        60 -> "MODERATE"
        80 -> "COMPLETE"
        else -> "?"
    }

    /** Robolectric: lets a test install again on its own application. */
    @androidx.annotation.VisibleForTesting
    internal fun resetForTest() {
        DiagnosticSink.setReceiver(null)
        nativeLog?.close()
        nativeLog = null
        installed = false
    }

    /** Robolectric: the zip the share sheet would get. */
    @androidx.annotation.VisibleForTesting
    internal fun zipForTest(context: Context): File = buildZip(context, files(context))

    private fun installCrashHandler(app: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            writeJavaCrash(app, thread, error)
            if (previous != null) previous.uncaughtException(thread, error)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun writeJavaCrash(app: Context, thread: Thread, error: Throwable) {
        // Never let the record hide the crash: any failure here is dropped and the previous handler still runs.
        try {
            // Test telemetry (off by default): the crash with the last events, written synchronously.
            fr.hexoria.volt.ev.telemetry.VoltTelemetry.crash(thread.name, error)
            val now = System.currentTimeMillis()
            val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
            val dir = dir(app).apply { mkdirs() }
            File(dir, ExitRecords.javaCrashStem(now) + ".txt")
                .writeText(ExitRecords.formatJavaCrash(now, thread.name, trace, appVersion(), device()))
        } catch (t: Throwable) {
            Log.e(TAG, "Cannot record the crash", t)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @Suppress("TooGenericExceptionCaught")
    private fun recordExitHistory(app: Context) {
        try {
            val am = app.getSystemService(ActivityManager::class.java) ?: return
            // 0 = every exit Android still holds for the package (it keeps them across app updates).
            val infos = am.getHistoricalProcessExitReasons(app.packageName, 0, 0)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val last = prefs.getLong(KEY_LAST_EXIT_MS, 0L)
            val history = infos.map { it.toRecord() }
            val newExits = ExitRecords.toRecord(history, last)
            if (newExits.isNotEmpty()) {
                val dir = dir(app).apply { mkdirs() }
                val byTime = infos.associateBy { it.timestamp }
                for (record in newExits) write(dir, record, byTime[record.timestampMs])
                prune(dir)
            }
            prefs.edit { putLong(KEY_LAST_EXIT_MS, ExitRecords.watermark(history, last)) }
        } catch (t: RuntimeException) {
            Log.e(TAG, "Cannot read the exit history", t)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun write(dir: File, record: ExitRecord, info: ApplicationExitInfo?) {
        val stem = ExitRecords.fileStem(record)
        var text = ExitRecords.format(record, appVersion(), device())
        if (info != null && ExitRecords.hasTrace(record.reason)) {
            val max = ExitRecords.maxTraceBytes(record.reason)
            // One byte more than kept tells whether the trace was cut.
            val bytes = readTrace(info, max + 1)
            if (bytes != null) {
                val truncated = bytes.size > max
                val kept = if (truncated) bytes.copyOf(max) else bytes
                if (record.reason == ExitRecords.REASON_ANR) {
                    text += "\n--- ANR trace ---\n" + String(kept, Charsets.UTF_8)
                } else {
                    // Native crash: Android 12+ gives the tombstone as protobuf (see docs/volt/BUILD.md).
                    File(dir, "$stem.tombstone.pb").writeBytes(kept)
                    text += "\n" + ExitRecords.tombstoneNote("$stem.tombstone.pb", kept.size, truncated) + "\n"
                }
            }
        }
        if (ExitRecords.kind(record.reason) == ExitKind.CRASH) {
            // The previous process's native log and breadcrumbs, when this exit is that process.
            val attached = DiagnosticFiles.attachPrevious(dir, stem, record.pid)
            val note = if (attached.isEmpty()) "none for this process" else attached.joinToString()
            text += "native log and breadcrumbs: $note\n"
        }
        File(dir, "$stem.txt").writeText(text)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readTrace(info: ApplicationExitInfo, max: Int): ByteArray? = try {
        info.traceInputStream?.use { it.readAtMost(max) }
    } catch (e: IOException) {
        Log.w(TAG, "No trace", e)
        null
    }

    private fun InputStream.readAtMost(max: Int): ByteArray {
        val buffer = ByteArray(max)
        var total = 0
        while (total < max) {
            val n = read(buffer, total, max - total)
            if (n < 0) break
            total += n
        }
        return buffer.copyOf(total)
    }

    private fun prune(dir: File) {
        val names = dir.list()?.filter { it.endsWith(".txt") }.orEmpty()
        val deleted = ExitRecords.toDelete(names)
        for (name in deleted + DiagnosticFiles.companionsOf(deleted)) File(dir, name).delete()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun ApplicationExitInfo.toRecord() = ExitRecord(
        timestampMs = timestamp,
        reason = reason,
        subReasonOrStatus = status,
        description = description,
        importance = importance,
        pssKb = pss,
        rssKb = rss,
        processName = processName,
        pid = pid,
    )

    fun files(context: Context): List<File> = dir(context).listFiles()
        ?.filter { it.isFile && !it.name.endsWith(".tmp") }
        ?.sortedByDescending { it.name }
        .orEmpty()

    /**
     * Settings > Privacy > Diagnostic: one zip with every incident file (exit records, tombstones, Java crashes, ANR
     * traces), the native log and breadcrumbs of the previous and of the running process, and a SUMMARY.txt that
     * separates real crashes from normal system kills.
     */
    @JvmStatic
    fun share(activity: Activity) {
        val files = files(activity)
        if (files.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setMessage(R.string.volt_diagnostics_none)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val zip = try {
            buildZip(activity, files)
        } catch (e: IOException) {
            Log.e(TAG, "Cannot build the diagnostics zip", e)
            return
        }
        val uri = FileProvider.getUriForFile(activity, activity.packageName + ".provider", zip)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/zip")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.volt_diagnostics_export)))
    }

    private fun buildZip(context: Context, files: List<File>): File {
        val records = files.filter { it.name.endsWith(".txt") }.associate { it.name to it.readText() }
        val others = files.filter { !it.name.endsWith(".txt") }.map { it.name }
        val ring = nativeLog
        val header = buildString {
            appendLine("VoltNav diagnostics, shared by the driver from Settings > Privacy > Diagnostic")
            appendLine("created: ${DiagnosticFiles.iso(System.currentTimeMillis())}")
            appendLine("app: ${appVersion()}")
            appendLine("device: ${device()}")
            if (ring != null && ring.failures > 0) appendLine("native log write failures: ${ring.failures}")
        }
        val summary = DiagnosticFiles.summary(records, others, header)
        val outDir = File(context.cacheDir, SHARE_DIR).apply {
            deleteRecursively()
            mkdirs()
        }
        val out = File(outDir, DiagnosticFiles.zipName(System.currentTimeMillis()))
        DiagnosticFiles.zip(files, summary, out)
        return out
    }

    private fun appVersion() = "${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    private fun device() = "${Build.MANUFACTURER} ${Build.MODEL}, API ${Build.VERSION.SDK_INT}"
}
