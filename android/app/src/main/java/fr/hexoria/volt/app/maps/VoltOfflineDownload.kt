package fr.hexoria.volt.app.maps

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.util.ConnectionState
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.ev.packs.DataPackAction
import fr.hexoria.volt.ev.packs.MapPart
import fr.hexoria.volt.ev.packs.OfflineJob
import fr.hexoria.volt.ev.packs.OfflineRegion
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
 * next start. Stopped by a full phone, it goes on once there is room, maps and packs together. A region the user
 * paused stays so until the user resumes it or asks for it again: another region asked for, the network, an invitation
 * or a new start do not wake it. Nothing goes on by itself with maps over mobile data that the user did not accept:
 * they wait for the Wi-Fi. Main thread only.
 */
object VoltOfflineDownload {
    fun interface Listener {
        /** Null when there is nothing to show. */
        fun onChange(view: OfflineView?)
    }

    private const val TAG = "VoltOffline"
    private const val KEY_JOB = "volt_offline_job"
    private const val RENDER_EVERY_MS = 300L
    private const val FIRST_NETWORK_MS = 1000L
    private const val SPACE_EVERY_MS = 10_000L

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @SuppressLint("StaticFieldLeak") // The application context.
    private var app: Context? = null
    private var job: OfflineJob? = null
    private var bytes = SearchBytes()

    /** Maps whose last download failed, with the error of the core. */
    private val errors = mutableMapOf<String, Int>()

    /** Pausing a map lets the next one of the queue start: not a wish of the user. */
    private var pausing = false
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

    /** The maps left wait for the Wi-Fi, or for the user to accept the mobile data. */
    var waitingForWifi = false
        private set

    private val retry = Runnable {
        retryPosted = false
        goOn(alone = true)
    }

    private var spacePosted = false

    /** Reads the free space only: nothing is asked of the server before there is room. */
    private val space = Runnable {
        spacePosted = false
        if (lastView?.needsSpace != true) return@Runnable
        if (roomAgain()) goOn(alone = true) else followSpace(lastView)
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
        // Waiting for the Wi-Fi, a start reads nothing: [goOn] does once it is there.
        val waits = going() && mobileDataNotAccepted() && VoltDataManager.isWifiOnly(context)
        if (!waits) VoltDataManager.checkAtStart(context)
    }

    /** Once the maps on the phone are known: goes on with a job left unfinished, its paused regions aside. */
    @JvmStatic
    fun resumeAtStart() {
        mapsKnown = true
        if (resumed) return
        resumed = true
        if (going()) goOn(alone = true) else render()
    }

    /** The job of the user: its packs are wanted before its maps are there, its paused regions wait. */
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
        save(j.copy(paused = j.maps.keys)) // first: the maps leaving the queue are not regions given up
        stopRetrying()
        pausing = true
        waiting(j.maps.keys).forEach { MapManager.nativePause(it) }
        pausing = false
        VoltDataManager.cancel()
        render()
    }

    /**
     * Goes on with [regions], or everything. The caller asked about mobile data when it had to
     * (MapManagerHelper.warnOn3g).
     */
    fun resume(regions: Set<String>? = null) {
        val j = job ?: return
        save(j.copy(paused = if (regions == null) emptySet() else j.paused - regions))
        failures = 0
        goOn()
    }

    /** This phone got an access: what was refused or never asked comes now, without another action. */
    fun accessGranted(context: Context) {
        errors.clear()
        failures = 0
        if (going()) goOn(alone = true) else VoltDataManager.keepUpToDate(context)
    }

    /** [regions] are those waiting for the Wi-Fi, not only another download going on beside them. */
    fun waitsForWifi(regions: Set<String>): Boolean = waitingForWifi &&
        waiting(regions).let { left -> left.isNotEmpty() && left.none { MapManager.nativeGetStatus(it) in QUEUED } }

    /** Asked for, not paused: a network failure of this map is tried again without the user. */
    @JvmStatic
    fun goesOnAlone(region: String): Boolean = region in job?.active.orEmpty()

    /** [regions] are all coming already, whoever asked: nothing to ask the user again. */
    fun brings(regions: Set<String>): Boolean = regions.all { goesOnAlone(it) && map(it) in COMING_MAPS }

    /** What the user can expect of the detailed search in [region], whether it belongs to a download or not. */
    fun search(region: String): SearchPart {
        val s = VoltDataManager.state
        val planned = region in s.regions
        val part =
            if (planned) SearchPart.ofRegion(s.actions, region, installed(s), s.running) else SearchPart.CHECKING
        return when {
            planned && (part.settled || part == SearchPart.DOWNLOADING) -> part
            s.lastError == VoltDataManager.ACCESS_DENIED -> SearchPart.DENIED
            s.lastError == VoltDataManager.NO_CATALOG -> SearchPart.NONE
            part == SearchPart.WAITING_WIFI || part == SearchPart.NO_SPACE || s.running -> part
            s.lastError != null || s.lastCancelled -> SearchPart.UNREACHABLE
            else -> part
        }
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

    private fun going() = !job?.active.isNullOrEmpty()

    /** [alone]: without the user, who then was not asked about mobile data. */
    private fun goOn(alone: Boolean = false) {
        val j = job ?: return
        stopRetrying()
        val left = waiting(j.active)
        waitingForWifi = alone && left.isNotEmpty() && mobileDataNotAccepted()
        if (waitingForWifi) {
            pausing = true
            left.forEach { MapManager.nativePause(it) }
            pausing = false
        } else {
            left.filterNot { MapManager.nativeGetStatus(it) in QUEUED }.toTypedArray()
                .let { if (it.isNotEmpty()) startMaps(it) }
        }
        // Nothing may come before the Wi-Fi: reading the catalog again at each try would only spend mobile data.
        app?.takeUnless { waitingForWifi && VoltDataManager.isWifiOnly(it) }?.let(VoltDataManager::downloadRegions)
        render()
    }

    private fun mobileDataNotAccepted() =
        ConnectionState.INSTANCE.isMobileConnected && !MapManager.nativeIsDownloadOn3gEnabled()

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
            for (leaf in leaves) {
                if (leaf.newStatus == CountryItem.STATUS_FAILED) {
                    errors[leaf.countryId] = reason(leaf.countryId, leaf.errorCode)
                    if (leaf.errorCode == CountryItem.ERROR_ACCESS_DENIED) app?.let(VoltTesters::verify)
                } else {
                    errors -= leaf.countryId
                    MapManagerHelper.closeError(leaf.countryId)
                }
            }
            val before = job
            val joined = leaves.filter { it.newStatus in QUEUED && asked(it.countryId) }.map { it.countryId }
            // Cancelled or deleted from another screen.
            val left = leaves.filter { it.newStatus in ABSENT && it.countryId in before?.active.orEmpty() }
                .filterNot { waitingForWifi }
                .map { it.countryId }
                .filterNot { MapManager.nativeHasLatestVersion(it) }.toSet() // the contour lines alone are missing
            if (joined.isNotEmpty() || left.isNotEmpty()) change(before, joined, left)
            render()
        }

        override fun onProgress(countryId: String, progress: MapManager.Progress) = renderSoon()
    }

    /** The core only knows that the file could not be written. */
    private fun reason(id: String, error: Int): Int =
        if (error == CountryItem.ERROR_UNKNOWN && !hasRoom(id)) CountryItem.ERROR_OOM else error

    private fun hasRoom(id: String): Boolean =
        MapManager.nativeHasSpaceToDownloadAmount(MapManager.nativeGetRemainingDownloadSize(arrayOf(id), true))

    /** A map in the queue that is new, or that the user had paused and asks for again from any screen. */
    private fun asked(id: String): Boolean {
        val j = job
        if (j == null || id !in j.maps) return true
        // A late notification of a map just paused is not a new request.
        return id in j.paused && !pausing && MapManager.nativeGetStatus(id) in QUEUED
    }

    private fun change(before: OfflineJob?, joined: List<String>, left: Set<String>) {
        // A finished download is not mixed with the next one.
        val base = before?.takeUnless { lastView?.status == OfflineStatus.READY } ?: OfflineJob().also { reset() }
        val sizes = joined.associateWith { MapManager.nativeGetRemainingDownloadSize(arrayOf(it), true) }
        val after = base.change(sizes, left)
        if (after.maps.isEmpty()) {
            save(null)
            VoltDataManager.cancel()
            return
        }
        save(after)
        // Not inside the storage notification, which still walks its observers.
        if (joined.isNotEmpty()) main.post { if (going()) app?.let(VoltDataManager::downloadRegions) }
    }

    private fun reset() {
        bytes = SearchBytes()
        errors.clear()
        failures = 0
        waitingForWifi = false
    }

    private fun save(new: OfflineJob?) {
        job = new
        prefs().edit { if (new == null) remove(KEY_JOB) else putString(KEY_JOB, new.encode()) }
        if (new == null) reset()
    }

    // ---- the packs -------------------------------------------------------------------------------------------------

    private fun onPacks() {
        if (job == null) {
            follow(null)
            return
        }
        val s = VoltDataManager.state
        if (s.totalBytes > 0) {
            // A second run only counts what the first one left.
            val total = maxOf(bytes.total, s.totalBytes)
            bytes = SearchBytes(total - (s.totalBytes - s.doneBytes), total)
        }
        render()
    }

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
        lastView = job?.let { j -> look(j).let { if (j === finished) settle(lastView, it) else it } }
        val v = lastView
        listeners.forEach { it.onChange(v) }
        follow(v)
        // Nothing to go on with at the next start. The screen keeps it until the next download.
        if (v?.status == OfflineStatus.READY && job !== finished) {
            finished = job
            prefs().edit { remove(KEY_JOB) }
        }
    }

    /**
     * Ready stays ready for this job: a later check of the packs, an update of them or a server down does not take it
     * back. But a search that was missing can still come, after an invitation or a new release: it is shown. And a
     * refusal is only true until a tester's access is accepted: whatever comes next replaces it.
     */
    private fun settle(before: OfflineView?, now: OfflineView): OfflineView {
        if (before == null || now.status == OfflineStatus.READY) return now
        val refusedBefore = before.search == SearchPart.DENIED && app?.let(VoltTesters::tester) == true
        val coming = refusedBefore || (now.search in COMING && before.search != SearchPart.READY)
        if (!coming) return before
        finished = null
        save(job)
        return now
    }

    private fun look(j: OfflineJob): OfflineView {
        val regions = j.maps.keys.map { OfflineRegion(it, map(it), search(it), it in j.paused) }
        val remaining = MapManager.nativeGetRemainingDownloadSize(j.maps.keys.toTypedArray(), true)
        return OfflineView.of(j, regions, remaining, bytes)
    }

    /** As ErrorCodeHelper: the core says unknown for a file it cannot write, never for the network. */
    private fun map(id: String): MapPart = when {
        MapManager.nativeHasLatestVersion(id) -> MapPart.INSTALLED
        MapManager.nativeGetStatus(id) in QUEUED -> MapPart.ACTIVE
        else -> partOf(errors[id])
    }

    private fun partOf(error: Int?): MapPart = when (error) {
        CountryItem.ERROR_ACCESS_DENIED -> MapPart.REFUSED
        CountryItem.ERROR_OOM -> MapPart.NO_SPACE
        CountryItem.ERROR_UNKNOWN -> MapPart.NOT_WRITTEN
        else -> MapPart.MISSING
    }

    /** Why the map [id] did not come, in the words of « My maps ». [error] is the one of the core. */
    @JvmStatic
    @StringRes
    fun whyFailed(id: String, error: Int): Int = VoltOfflineCard.missingOf(partOf(reason(id, error)))

    /** Tries again by itself while something is missing that only the network or the server can give. */
    private fun follow(v: OfflineView?) {
        val serverMissing = v?.needsServer == true
        // While it runs too: the phone may leave the Wi-Fi, with maps still in the queue.
        val expecting = v != null && (v.needsWifi || v.status == OfflineStatus.RUNNING)
        if (serverMissing || expecting || behind()) {
            watchNetwork()
        } else {
            unwatchNetwork()
        }
        followSpace(v)
        if (!serverMissing) {
            stopRetrying()
        } else if (!retryPosted) {
            retryPosted = true
            main.postDelayed(retry, OfflineView.retryDelayMs(failures++))
        }
    }

    private fun followSpace(v: OfflineView?) {
        if (v?.needsSpace != true) {
            main.removeCallbacks(space)
            spacePosted = false
        } else if (!spacePosted) {
            spacePosted = true
            main.postDelayed(space, SPACE_EVERY_MS)
        }
    }

    private fun roomAgain(): Boolean {
        val full = waiting(job?.active.orEmpty()).filter { map(it) == MapPart.NO_SPACE }
        // The search files wait for the maps: both must not fight for the same room.
        return if (full.isEmpty()) app?.let(VoltDataManager::hasRoomAgain) == true else full.any(::hasRoom)
    }

    /** Without a download, the packs of the maps already here can still wait for the server or the Wi-Fi. */
    private fun behind(): Boolean {
        val s = VoltDataManager.state
        if (going() || s.running) return false
        val failed = s.lastError != null && s.lastError !in SAID
        return failed || s.actions.any { it is DataPackAction.WaitingForWifi }
    }

    private fun stopRetrying() {
        main.removeCallbacks(retry)
        retryPosted = false
    }

    private fun watchNetwork() {
        if (network != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            // Called at once for a network already there: only the next ones are news.
            private val since = SystemClock.elapsedRealtime()

            override fun onAvailable(network: Network) {
                if (SystemClock.elapsedRealtime() - since > FIRST_NETWORK_MS) main.post { onNetwork() }
            }
        }
        val manager = app?.getSystemService(ConnectivityManager::class.java) ?: return
        // The network in use, not any one: on arrival of the Wi-Fi the phone may still be on mobile data.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            manager.registerDefaultNetworkCallback(callback)
        } else {
            manager.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
        }
        network = callback
    }

    private fun onNetwork() {
        failures = 0
        if (going() && job !== finished) goOn(alone = true) else app?.let(VoltDataManager::keepUpToDate)
    }

    private fun unwatchNetwork() {
        network?.let { app?.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        network = null
    }

    private fun prefs(context: Context? = app) = PreferenceManager.getDefaultSharedPreferences(requireNotNull(context))

    internal val QUEUED =
        setOf(CountryItem.STATUS_PROGRESS, CountryItem.STATUS_ENQUEUED, CountryItem.STATUS_APPLYING)
    private val ABSENT = setOf(CountryItem.STATUS_DOWNLOADABLE, CountryItem.STATUS_UPDATABLE)

    private val COMING_MAPS = setOf(MapPart.INSTALLED, MapPart.ACTIVE, MapPart.MISSING)
    private val COMING = setOf(SearchPart.DOWNLOADING, SearchPart.WAITING_WIFI, SearchPart.NO_SPACE)

    /** Answers of the server, not a network that will come back. */
    private val SAID = setOf(VoltDataManager.ACCESS_DENIED, VoltDataManager.NO_CATALOG)

    /** Tests share one process. */
    internal fun resetForTests() {
        main.removeCallbacksAndMessages(null)
        app = null
        job = null
        finished = null
        lastView = null
        renderPosted = false
        retryPosted = false
        spacePosted = false
        mapsKnown = false
        resumed = false
        listeners.clear()
        network = null
        reset()
    }
}
