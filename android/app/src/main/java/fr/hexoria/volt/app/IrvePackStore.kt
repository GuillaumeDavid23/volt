package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import fr.hexoria.volt.ev.IrveCsv
import fr.hexoria.volt.ev.IrvePack
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Where the IRVE station pack comes from: the one bundled in the APK, or a newer one the user downloaded
 * from Réglages > Véhicule électrique. The download streams the consolidated CSV (about 130 MB) through
 * [IrveCsv] and keeps only the pack (about 1 MB); the CSV is never stored.
 */
object IrvePackStore {
    private const val TAG = "VoltIrve"
    private const val ASSET = "volt/irve_stations.pack"
    private const val FILE = "volt/irve_stations.pack"

    /** Consolidated, deduplicated static IRVE (docs/volt/CHARGING_DATA.md). */
    private const val DOWNLOAD_URL = "https://transport.data.gouv.fr/resources/84013/download"
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 60_000
    private const val MIN_KEPT_SHARE = 0.8

    fun interface Callback {
        /** Main thread. [error] is null on success. */
        fun onDone(error: String?)
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    var isUpdating = false
        private set

    private fun downloaded(context: Context) = File(context.filesDir, FILE)

    /**
     * Opens the newest pack by source date: the downloaded one, unless an app update bundled a newer one.
     * A downloaded pack that cannot be read is ignored.
     */
    fun open(context: Context): InputStream {
        val file = downloaded(context)
        if (file.exists()) {
            try {
                val fileDate = file.inputStream().use { IrvePack.sourceDate(IrvePack.readHeaderGzip(it)) }
                val assetDate = context.assets.open(ASSET).use { IrvePack.sourceDate(IrvePack.readHeaderGzip(it)) }
                if (fileDate != null && fileDate >= (assetDate ?: "")) return file.inputStream()
            } catch (e: IOException) {
                Log.w(TAG, "Ignoring unreadable downloaded pack", e)
            }
        }
        return context.assets.open(ASSET)
    }

    /** Downloads and converts the latest IRVE file, then reloads stations. Ignored while one is running. */
    fun update(context: Context, callback: Callback) {
        if (isUpdating) return
        isUpdating = true
        val app = context.applicationContext
        worker.execute {
            // Any failure (network, bad file, low memory) must end the update and reach the UI.
            val failure = runCatching { download(downloaded(app)) }.exceptionOrNull()
            failure?.let { Log.w(TAG, "IRVE update failed", it) }
            if (failure == null) VoltRouteCharging.reloadPack()
            isUpdating = false
            main.post { callback.onDone(failure?.let { it.message ?: it.javaClass.simpleName }) }
        }
    }

    private fun download(target: File) {
        val connection = URL(DOWNLOAD_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        target.parentFile?.mkdirs()
        val tmp = File(target.path + ".tmp")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            val stats = connection.inputStream.bufferedReader(Charsets.UTF_8).use { csv ->
                tmp.outputStream().use { IrveCsv.toPack(csv, it, today) }
            }
            Log.i(TAG, "IRVE converted: $stats")
            // A truncated answer must not replace a working pack: the station count cannot drop by much.
            val count = tmp.inputStream().use { IrvePack.readGzip(it) }.stations.size
            val minimum = maxOf(1, (VoltRouteCharging.stationCount * MIN_KEPT_SHARE).toInt())
            if (count < minimum || !tmp.renameTo(target)) throw IOException("Unusable pack ($count stations)")
        } finally {
            connection.disconnect()
            tmp.delete()
        }
    }
}
