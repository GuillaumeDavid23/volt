package fr.hexoria.volt.app.maps

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.ev.packs.MapsPart
import fr.hexoria.volt.ev.packs.OfflineJob
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchBytes
import fr.hexoria.volt.ev.packs.SearchPart
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Maps and their search files as one download. Whatever screen asks for a map (around you, a trip, the list of
 * regions, the car), its region joins the job, and [VoltDataManager] brings the packs of the same region: nothing else
 * to ask for. The maps never wait for the packs, nor for the tester server that opens them.
 *
 * Cut, the job goes on by itself: when the network is back, after a growing wait while the app is alive, and at the
 * next start. Main thread only.
 */
object VoltOfflineDownload {
    fun interface Listener {
        /** Null when there is nothing to show. */
        fun onChange(view: OfflineView?)
    }

    private const val TAG = "VoltOffline"
    private const val KEY_JOB = "volt_offline_job"
    private const val RENDER_EVERY_MS = 300L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @SuppressLint("StaticFieldLeak") // The application context.
    private var app: Context? = null
    private var job: OfflineJob? = null
    private var bytes = SearchBytes()
    private var denied = false
    private var failures = 0
    private var network: ConnectivityManager.NetworkCallback? = null
    private var renderPosted = false

    /** The job last seen complete. */
    private var finished: OfflineJob? = null
    private var lastView: OfflineView? = null

    /** The core knows the maps on the phone: it can be asked about them. */
    private var mapsKnown = false
    private var resumed = false
    private var retryPosted = false

    private val retry = Runnable {
        retryPosted = false
        goOn()
    }

    /** The download shown now, null when there is none. */
    val view: OfflineView? get() = lastView

    // ---- life ------------------------------------------------------------------------------------------------------

    /**
     * Once the core is up. From then on every map asked for joins the job. The check of the packs at the start comes
     * from here, after the job is read: it must know what the user paused.
     */
    @JvmStatic
    fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        job = OfflineJob.decode(prefs().getString(KEY_JOB, null))
        MapManager.nativeSubscribe(maps)
        VoltDataManager.addListener { onPacks() }
        VoltDataManager.checkAtStart(context)
    }

    /** Once the maps on the phone are known: goes on with a job left unfinished, unless the user paused it. */
    @JvmStatic
    fun resumeAtStart() {
        mapsKnown = true
        if (resumed) return
        resumed = true
        if (job?.paused == false) goOn() else render()
    }

    /** The job of the user, paused or not: its packs are wanted before its maps are there. */
    fun job(context: Context): OfflineJob? = job ?: OfflineJob.decode(prefs(context).getString(KEY_JOB, null))

    fun addListener(listener: Listener) {
        listeners += listener
        listener.onChange(lastView)
    }

    fun removeListener(listener: Listener) {
        listeners -= listener
    }

    // ---- actions of the user ---------------------------------------------------------------------------------------

    /** Stops everything and keeps what is received. */
    fun pause() {
        val j = job ?: return
        save(j.copy(paused = true)) // first: the maps leaving the queue are not regions given up
        stopRetrying()
        waiting(j.maps.keys).forEach { MapManager.nativePause(it) }
        VoltDataManager.cancel()
        render()
    }

    /** The caller asked about mobile data when it had to (MapManagerHelper.warnOn3g). */
    fun resume() {
        failures = 0
        goOn()
    }

    /** Gives up what is not there yet. The maps and packs installed stay. */
    fun forget() {
        val left = job?.let { waiting(it.maps.keys) }.orEmpty()
        val finished = lastView?.status == OfflineStatus.READY
        save(null)
        left.forEach { MapManager.cancel(it) }
        if (!finished) VoltDataManager.cancel()
        render()
    }

    // ---- the job ---------------------------------------------------------------------------------------------------

    private fun goOn() {
        val j = job ?: return
        save(j.copy(paused = false))
        stopRetrying()
        val left = waiting(j.maps.keys)
        if (left.isNotEmpty()) startMaps(left.toTypedArray())
        app?.let(VoltDataManager::downloadAll)
        render()
    }

    private fun startMaps(ids: Array<String>) {
        val context = app ?: return
        try {
            MapManagerHelper.startDownload(context, ids, true)
        } catch (e: IllegalStateException) {
            // The network came back with the app in the background, where no foreground service may start.
            Log.w(TAG, "Without the download service: ${e.message}")
            MapManager.startDownload(ids, true)
        }
    }

    private fun waiting(ids: Set<String>): List<String> = ids.filterNot { MapManager.nativeHasLatestVersion(it) }

    private val maps = object : MapManager.StorageCallback {
        override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
            val leaves = data.filter { it.isLeafNode && !it.countryId.startsWith("World") }
            if (leaves.isEmpty()) return
            mapsKnown = true
            denied = leaves.fold(denied) { d, leaf ->
                if (leaf.newStatus ==
                    CountryItem.STATUS_FAILED
                ) {
                    leaf.errorCode == CountryItem.ERROR_ACCESS_DENIED
                } else {
                    d
                }
            }
            val before = job
            val known = before?.maps?.keys.orEmpty()
            val joined = leaves.filter { it.newStatus in QUEUED && it.countryId !in known }.map { it.countryId }
            // Cancelled or deleted from another screen.
            val left = leaves.filter { it.newStatus in ABSENT && it.countryId in known }.map { it.countryId }
                .filterNot { MapManager.nativeHasLatestVersion(it) }.toSet() // the contour lines alone are missing
            if (joined.isNotEmpty() || (left.isNotEmpty() && before?.paused == false)) {
                change(before, joined, left)
            }
            render()
        }

        override fun onProgress(countryId: String, progress: MapManager.Progress) = renderSoon()
    }

    private fun change(before: OfflineJob?, joined: List<String>, left: Set<String>) {
        // A finished download is not mixed with the next one.
        val base = before?.takeUnless { lastView?.status == OfflineStatus.READY } ?: OfflineJob().also { reset() }
        val sizes = joined.associateWith { MapManager.nativeGetRemainingDownloadSize(arrayOf(it), true) }
        val after = OfflineJob(base.maps - left + sizes)
        if (after.maps.isEmpty()) {
            save(null)
            VoltDataManager.cancel()
            return
        }
        save(after)
        // Not inside the storage notification, which still walks its observers.
        if (joined.isNotEmpty()) main.post { if (job?.paused == false) app?.let(VoltDataManager::downloadAll) }
    }

    private fun reset() {
        bytes = SearchBytes()
        denied = false
        failures = 0
    }

    private fun save(new: OfflineJob?) {
        job = new
        prefs().edit { if (new == null) remove(KEY_JOB) else putString(KEY_JOB, new.encode()) }
        if (new == null) reset()
    }

    // ---- the packs -------------------------------------------------------------------------------------------------

    private fun onPacks() {
        if (job == null) return
        val s = VoltDataManager.state
        if (s.totalBytes > 0) {
            // A second run only counts what the first one left.
            val total = maxOf(bytes.total, s.totalBytes)
            bytes = SearchBytes(total - (s.totalBytes - s.doneBytes), total)
        }
        render()
    }

    private fun search(regions: Set<String>): SearchPart {
        val s = VoltDataManager.state
        val planned = s.regions.containsAll(regions)
        return when {
            s.lastError == VoltDataManager.ACCESS_DENIED -> SearchPart.DENIED
            s.lastError == VoltDataManager.NO_CATALOG -> SearchPart.NONE
            s.running && !planned -> SearchPart.CHECKING
            s.running -> part(regions)
            s.lastError != null || s.lastCancelled -> SearchPart.UNREACHABLE
            !planned -> SearchPart.CHECKING
            else -> part(regions)
        }
    }

    private fun part(regions: Set<String>) =
        VoltDataManager.state.let { SearchPart.of(it.actions, regions, installed(it)) }

    private fun installed(s: VoltDataManager.State) = s.installed.map { it.id }.toSet()

    // ---- what is shown ---------------------------------------------------------------------------------------------

    private fun renderSoon() {
        if (renderPosted) return
        renderPosted = true
        main.postDelayed({ render() }, RENDER_EVERY_MS)
    }

    private fun render() {
        renderPosted = false
        if (!mapsKnown) return
        // Ready stays ready for this job: a later check of the packs, or a server down, does not take it back.
        if (job == null || job !== finished) lastView = job?.let(::look)
        val v = lastView
        listeners.forEach { it.onChange(v) }
        follow(v)
        // Nothing to go on with at the next start. The screen keeps it until the next download.
        if (v?.status == OfflineStatus.READY && job !== finished) {
            finished = job
            prefs().edit { remove(KEY_JOB) }
        }
    }

    private fun look(j: OfflineJob): OfflineView {
        val ids = j.maps.keys
        val status = ids.map { MapManager.nativeGetStatus(it) }
        val part = MapsPart(
            remainingBytes = MapManager.nativeGetRemainingDownloadSize(ids.toTypedArray(), true),
            ready = ids.count { MapManager.nativeHasLatestVersion(it) },
            active = status.count { it in QUEUED },
            denied = denied,
        )
        val packs = VoltDataManager.state
        return OfflineView.of(j, part, search(ids), bytes)
            .copy(without = SearchPart.without(packs.actions, ids, installed(packs)))
    }

    /** Tries again by itself while something is missing that only the network or the server can give. */
    private fun follow(v: OfflineView?) {
        val serverMissing = v?.status == OfflineStatus.INTERRUPTED ||
            (v?.status == OfflineStatus.MAPS_READY && v.search == SearchPart.UNREACHABLE)
        val wifiMissing = v?.status == OfflineStatus.MAPS_READY && v.search == SearchPart.WAITING_WIFI
        if (serverMissing || wifiMissing) {
            watchNetwork()
        } else if (v?.status != OfflineStatus.RUNNING) {
            unwatchNetwork()
        }
        if (!serverMissing) {
            stopRetrying()
        } else if (!retryPosted) {
            retryPosted = true
            main.postDelayed(retry, OfflineView.retryDelayMs(failures++))
        }
    }

    private fun stopRetrying() {
        main.removeCallbacks(retry)
        retryPosted = false
    }

    private fun watchNetwork() {
        if (network != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            // Called at once for a network already there: only the next ones are news.
            private val since = System.currentTimeMillis()

            override fun onAvailable(network: Network) {
                if (System.currentTimeMillis() - since > RENDER_EVERY_MS) main.post { resumeOnNetwork() }
            }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        app?.getSystemService(ConnectivityManager::class.java)?.registerNetworkCallback(request, callback) ?: return
        network = callback
    }

    private fun resumeOnNetwork() {
        if (job?.paused != false) return
        failures = 0
        goOn()
    }

    private fun unwatchNetwork() {
        network?.let { app?.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        network = null
    }

    private fun prefs(context: Context? = app) = PreferenceManager.getDefaultSharedPreferences(requireNotNull(context))

    private val QUEUED =
        setOf(CountryItem.STATUS_PROGRESS, CountryItem.STATUS_ENQUEUED, CountryItem.STATUS_APPLYING)
    private val ABSENT = setOf(CountryItem.STATUS_DOWNLOADABLE, CountryItem.STATUS_UPDATABLE)

    /** Tests share one process. */
    internal fun resetForTests() {
        main.removeCallbacksAndMessages(null)
        app = null
        job = null
        finished = null
        lastView = null
        renderPosted = false
        retryPosted = false
        mapsKnown = false
        resumed = false
        listeners.clear()
        network = null
        reset()
    }
}
