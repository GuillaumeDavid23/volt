package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.IrvePackChecks
import fr.hexoria.volt.ev.IrvePackUpdater
import fr.hexoria.volt.ev.LoadedPack
import fr.hexoria.volt.ev.PackCandidate
import fr.hexoria.volt.ev.tables.DataTable
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Where the IRVE station pack comes from: the one of [VoltTables] (the APK or our server), or a newer one the user
 * downloaded from Réglages > Véhicule électrique. The download streams the consolidated CSV (about 130 MB) through
 * [IrvePackUpdater] and keeps only the pack (about 1 MB); the CSV is never stored.
 *
 * The update state lives here, not in a screen, so any screen instance can observe an update started by
 * another one (rotation, leaving and coming back).
 */
object IrvePackStore {
    private const val TAG = "VoltIrve"
    private const val FILE = "volt/irve_stations.pack"

    /** Consolidated, deduplicated static IRVE (docs/volt/CHARGING_DATA.md). */
    private const val DOWNLOAD_URL = "https://transport.data.gouv.fr/resources/84013/download"
    private const val CONNECT_TIMEOUT_MS = 30_000
    private const val READ_TIMEOUT_MS = 60_000

    /** Snapshot of the update, delivered on the main thread. */
    data class State(
        val running: Boolean = false,
        val phase: IrvePackUpdater.Phase? = null,
        val bytesRead: Long = 0,
        val totalBytes: Long? = null,
        /** Why the last update failed, null after a success or before any update. The details are in the log. */
        val lastFailure: Failure? = null,
        val lastCancelled: Boolean = false,
    )

    enum class Failure { NO_CONNECTION, OTHER }

    fun interface Listener {
        fun onChange(state: State)
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    private var updater: IrvePackUpdater? = null

    /** The update the Cancel button acts on. Main thread. */
    private var currentRun: IrvePackUpdater.Run? = null

    /** Main thread only. */
    var state = State()
        private set

    /** Main thread. Delivers the current state at once. */
    fun addListener(listener: Listener) {
        listeners += listener
        listener.onChange(state)
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    /** Main thread. */
    private fun setState(newState: State) {
        state = newState
        listeners.forEach { it.onChange(newState) }
    }

    private fun downloaded(context: Context) = File(context.filesDir, FILE)

    private fun updater(context: Context): IrvePackUpdater =
        updater ?: IrvePackUpdater(downloaded(context.applicationContext)).also { updater = it }

    /**
     * Newest usable pack by source date: the downloaded one, unless it is damaged or an app update bundled a
     * newer one. Falls back to the APK pack. Background thread.
     */
    fun load(context: Context): LoadedPack? {
        val file = downloaded(context)
        // A process killed during an update may leave a temporary file; the installed pack is intact.
        updater(context).cleanLeftovers()
        val candidates = buildList {
            if (file.exists()) add(PackCandidate("downloaded") { file.inputStream() })
            add(PackCandidate("bundled") { VoltTables.open(context, DataTable.CHARGERS) })
        }
        return IrvePackChecks.loadNewest(candidates) { name, error ->
            Log.w(TAG, "Skipping the $name station pack", error)
        }
    }

    /** Main thread. Starts an update unless one is running. */
    fun update(context: Context) {
        if (state.running) return
        val updater = updater(context)
        // Created here, before the worker starts, so a cancel during the connection is never lost.
        val run = IrvePackUpdater.Run { phase, read, length ->
            main.post { setState(State(running = true, phase = phase, bytesRead = read, totalBytes = length)) }
        }
        currentRun = run
        setState(State(running = true, phase = IrvePackUpdater.Phase.DOWNLOADING))
        val app = context.applicationContext
        worker.execute { runUpdate(app, updater, run) }
    }

    /** Main thread. Stops the running update, even while connecting; the installed pack is kept. */
    fun cancel() {
        currentRun?.cancel()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun runUpdate(context: Context, updater: IrvePackUpdater, run: IrvePackUpdater.Run) {
        var result = State()
        try {
            download(context, updater, run).install()
        } catch (e: Throwable) {
            // Network, bad file, low memory: whatever happens, the update must end and the screen must know.
            // A cancel during the connection surfaces as a closed socket: the run says what really happened.
            if (run.isCancelled) {
                Log.i(TAG, "IRVE update cancelled", e)
                result = State(lastCancelled = true)
            } else {
                Log.w(TAG, "IRVE update failed", e)
                result = State(lastFailure = failure(e))
            }
        } finally {
            main.post {
                if (currentRun === run) currentRun = null
                setState(result)
            }
        }
    }

    /** The network, or something the driver can do nothing about: a refusal of the server, a damaged file. */
    @VisibleForTesting
    internal fun failure(e: Throwable): Failure {
        val network = generateSequence(e) { it.cause }.any {
            it is UnknownHostException || it is SocketException || it is SocketTimeoutException
        }
        return if (network) Failure.NO_CONNECTION else Failure.OTHER
    }

    private fun download(
        context: Context,
        updater: IrvePackUpdater,
        run: IrvePackUpdater.Run,
    ): VoltRouteCharging.Stations {
        var connection: HttpURLConnection? = null
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val current = IrvePackUpdater.Current(VoltRouteCharging.packDate, VoltRouteCharging.stationCount)
        try {
            return updater.update(
                run = run,
                open = { open(run).also { connection = it.second }.first },
                today = today,
                current = current,
                // Built before the pack is installed: if this fails, disk and memory keep the old pack.
                prepare = { VoltRouteCharging.Stations.of(it, VoltRouteCharging.abroad(context)) },
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(run: IrvePackUpdater.Run): Pair<IrvePackUpdater.Download, HttpURLConnection> {
        val connection = URL(DOWNLOAD_URL).openConnection() as HttpURLConnection
        // Cancel aborts a connection blocked on the network instead of waiting for its timeout.
        run.whenCancelled { connection.disconnect() }
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        // A compressed transfer would make Content-Length differ from the bytes read.
        connection.setRequestProperty("Accept-Encoding", "identity")
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("HTTP $code")
        }
        val total = connection.contentLengthLong.takeIf { it > 0 }
        return IrvePackUpdater.Download(connection.inputStream, total) to connection
    }
}
