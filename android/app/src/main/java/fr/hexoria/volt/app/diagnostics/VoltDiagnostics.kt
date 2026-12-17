package fr.hexoria.volt.app.diagnostics

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.content.edit
import app.organicmaps.BuildConfig
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.diagnostics.ExitRecord
import fr.hexoria.volt.ev.diagnostics.ExitRecords
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Local crash diagnostics (Alpha 4): why the process ended last time, and the stack trace of Java crashes.
 * Files go to files/diagnostics/ and leave the phone only when the driver shares them from the settings.
 * Nothing is sent anywhere automatically.
 */
object VoltDiagnostics {
    private const val TAG = "VoltDiagnostics"
    private const val DIR = "diagnostics"
    private const val PREFS = "volt_diagnostics"
    private const val KEY_LAST_EXIT_MS = "last_exit_ms"

    @Volatile
    private var installed = false

    fun dir(context: Context): File = File(context.filesDir, DIR)

    /** From Application.onCreate: crash handler now, exit history on a background thread. No native call. */
    @JvmStatic
    fun install(context: Context) {
        val app = context.applicationContext
        if (installed) return
        installed = true
        installCrashHandler(app)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Thread({ recordExitHistory(app) }, "VoltExitHistory").start()
        }
    }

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
            val bytes = readTrace(info)
            if (bytes != null) {
                if (record.reason == ExitRecords.REASON_ANR) {
                    text += "\n--- ANR trace ---\n" + String(bytes, Charsets.UTF_8)
                } else {
                    // Native crash: Android 12+ gives the tombstone as protobuf (decode with a tombstone tool).
                    File(dir, "$stem.tombstone.pb").writeBytes(bytes)
                    text += "\ntrace: $stem.tombstone.pb (${bytes.size} bytes, truncated to " +
                        "${ExitRecords.MAX_TRACE_BYTES})\n"
                }
            }
        }
        File(dir, "$stem.txt").writeText(text)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readTrace(info: ApplicationExitInfo): ByteArray? = try {
        info.traceInputStream?.use { it.readAtMost(ExitRecords.MAX_TRACE_BYTES) }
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
        for (name in ExitRecords.toDelete(names)) {
            File(dir, name).delete()
            File(dir, name.removeSuffix(".txt") + ".tombstone.pb").delete()
        }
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
    )

    fun files(context: Context): List<File> =
        dir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.name }.orEmpty()

    /** Settings > Privacy > Diagnostic: shares the incident files through the system share sheet. */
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
        val uris = ArrayList(files.map { FileProvider.getUriForFile(activity, activity.packageName + ".provider", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("text/plain")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, activity.getString(R.string.volt_diagnostics_export)))
    }

    private fun appVersion() = "${BuildConfig.APPLICATION_ID} ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    private fun device() = "${Build.MANUFACTURER} ${Build.MODEL}, API ${Build.VERSION.SDK_INT}"
}
