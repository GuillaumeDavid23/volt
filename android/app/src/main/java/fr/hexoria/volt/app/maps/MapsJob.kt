package fr.hexoria.volt.app.maps

import android.app.Activity
import android.os.Handler
import android.os.Looper
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.maps.DownloadEta
import fr.hexoria.volt.ev.trip.TripKey

/**
 * The download of the maps [ids] the trip to [destination] waits for ([VoltMapsDownload] shows it). It holds no screen:
 * the sheet closed or the phone turned, the maps still arrive and the route is still computed. Main thread.
 */
internal class MapsJob(
    val ids: Array<String>,
    val destination: String?,
    private val onChanged: (MapsJob) -> Unit,
    private val onDone: (MapsJob) -> Unit,
) {
    enum class State { ASK, RUNNING, STOPPED, FAILED }

    /** What the driver sees of it, to put back on a new screen. */
    enum class View { NONE, SHEET, REMINDER }

    var state = State.ASK
        private set
    var denied = false
        private set

    /** The phone could not write a map (storage full, most often): not a lost connection. */
    var notWritten = false
        private set

    /**
     * Accepted on the Wi-Fi, which the phone left: [VoltOfflineDownload], which every map asked for joins, paused the
     * maps until the Wi-Fi is back or the driver accepts the mobile data.
     */
    var waitingForWifi = false
        private set
    private var waitIsNews = false
    var view = View.NONE
    val eta = DownloadEta()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var slot = 0
    private var finished = false

    /** The trip it was asked for is still the one being prepared. */
    fun isForTrip(): Boolean = RoutingController.get().isPlanning && destination == destination()

    fun start(activity: Activity) {
        eta.reset()
        if (waitingForWifi) {
            VoltOfflineDownload.resume(ids.toSet())
            return
        }
        // Maps first, the route needs only them; the contour lines of the same regions are queued behind them.
        // Without them the downloader showed every region as to update right after the trip (« Update All (38 MB) »).
        MapManagerHelper.startDownload(activity, ids, false)
        MapManagerHelper.startDownload(activity, ids, true)
        state = State.RUNNING
        subscribe()
        onChanged(this)
    }

    /** These maps are already coming (the app restarted, or they were asked for elsewhere). */
    fun follow() {
        state = State.RUNNING
        subscribe()
        waitIsNews = false // the sheet opens with it
    }

    fun stop() {
        // Stops the contour lines too; the maps already installed are kept.
        ids.forEach { MapManager.cancel(it, true) }
        state = State.STOPPED
        onChanged(this)
    }

    /** True once per wait: the driver is told, not each time a map changes state. */
    fun takeWaitNews(): Boolean = waitIsNews.also { waitIsNews = false }

    private val network = VoltOfflineDownload.Listener {
        val waiting = held()
        if (waiting != waitingForWifi) {
            // Losing the Wi-Fi first cuts the maps, seen as a failure, then the phone goes to mobile data.
            if (waiting) state = State.RUNNING
            waitingForWifi = waiting
            waitIsNews = waiting
            onChanged(this)
        }
    }

    private fun held(): Boolean {
        val wanted = state == State.RUNNING || (state == State.FAILED && !denied)
        return wanted && VoltOfflineDownload.waitsForWifi(ids.toSet())
    }

    /** Started again by itself after a cut: no longer a failure. */
    private fun goesOn(): Boolean {
        if (state != State.FAILED) return false
        val now = ids.map { MapManager.nativeGetStatus(it) }
        return CountryItem.STATUS_FAILED !in now && now.any { it in VoltOfflineDownload.QUEUED }
    }

    fun unsubscribe() {
        finished = true
        VoltOfflineDownload.removeListener(network)
        if (slot != 0) MapManager.nativeUnsubscribe(slot)
        slot = 0
    }

    private fun subscribe() {
        if (slot != 0) return
        VoltOfflineDownload.addListener(network)
        slot = MapManager.nativeSubscribe(object : MapManager.StorageCallback {
            override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
                val failed = data.filter { it.countryId in ids && it.newStatus == CountryItem.STATUS_FAILED }
                if (failed.isNotEmpty()) {
                    state = State.FAILED
                    denied = failed.any { it.errorCode == CountryItem.ERROR_ACCESS_DENIED }
                    notWritten = failed.any { it.errorCode == CountryItem.ERROR_UNKNOWN }
                    if (held()) state = State.RUNNING
                } else if (goesOn()) {
                    eta.reset()
                    state = State.RUNNING
                }
                // Never unsubscribe inside the storage notification: Storage::NotifyStatusChanged is still walking
                // its observers (native crash at the end of the download, 17/12 replays). Finish on the next loop.
                if (ids.all { MapManager.nativeHasLatestVersion(it) }) {
                    mainHandler.post { done() }
                } else {
                    onChanged(this@MapsJob)
                }
            }

            override fun onProgress(countryId: String, progress: MapManager.Progress) {
                if (countryId in ids) onChanged(this@MapsJob)
            }
        })
    }

    private fun done() {
        if (finished) return
        finished = true
        onDone(this)
    }

    companion object {
        fun destination(): String? = Framework.nativeGetRoutePoints().lastOrNull()
            ?.let { TripKey.place(it.mLat, it.mLon) }
    }
}
