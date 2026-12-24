package fr.hexoria.volt.app.maps

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.downloader.ErrorCodeHelper
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.routing.ResultCodesHelper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.ev.maps.DownloadEta
import fr.hexoria.volt.ev.trip.TripKey
import java.lang.ref.WeakReference

/**
 * The maps a trip needs, in one sheet instead of two dialogs in a row: which regions and how much, one button to
 * download and prepare the trip, then the real progress (bytes and regions, a time left only when the rate is
 * steady), stop and resume. Regions already downloaded are kept when the download stops; the trip is prepared as
 * soon as the last one is there.
 */
class VoltMapsDownload private constructor(
    private val activity: Activity,
    private val ids: Array<String>,
    /** Started without the sheet: the driver already accepted the maps of this trip. The sheet shows on failure. */
    private var silent: Boolean = false,
) {
    private val dialog = BottomSheetDialog(activity)
    private val view: View = LayoutInflater.from(activity).inflate(R.layout.volt_maps_download, null)
    private val bar = view.findViewById<LinearProgressIndicator>(R.id.volt_maps_dl_bar)
    private val progress = view.findViewById<TextView>(R.id.volt_maps_dl_progress)
    private val main = view.findViewById<MaterialButton>(R.id.volt_maps_dl_main)
    private val second = view.findViewById<MaterialButton>(R.id.volt_maps_dl_second)
    private val eta = DownloadEta()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var slot = 0
    private var state = State.ASK
    private var denied = false
    private var finished = false

    private enum class State { ASK, RUNNING, STOPPED, FAILED }

    private fun show() {
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val size = MapManager.nativeGetRemainingDownloadSize(ids, true)
        val names = ids.map { CountryItem.fill(it).name }
        view.findViewById<TextView>(R.id.volt_maps_dl_what).text = activity.resources.getQuantityString(
            R.plurals.volt_maps_dl_regions,
            ids.size,
            ids.size,
            StringUtils.getFileSizeString(activity, size),
        ) + " : " + names.joinToString(", ")
        dialog.setOnDismissListener {
            unsubscribe()
            // « Later », or closed once stopped or failed: the route stays unbuilt and Start greyed, so say why and
            // offer the download again (campaign 3: nothing explained it, the trip had to be started again).
            if (!finished && state != State.RUNNING) remind(activity, ids)
        }
        // An open download that is not finished stays the driver's choice: no automatic route cancel here.
        render()
        dialog.show()
    }

    private fun start() {
        consentFor = destination()
        eta.reset()
        // Maps first, the route needs only them; the contour lines of the same regions are queued behind them.
        // Without them the downloader showed every region as to update right after the trip (« Update All (38 MB) »).
        MapManagerHelper.startDownload(activity, ids, false)
        MapManagerHelper.startDownload(activity, ids, true)
        state = State.RUNNING
        subscribe()
        render()
    }

    private fun stop() {
        // Stops the contour lines too; the maps already installed are kept.
        ids.forEach { MapManager.cancel(it, true) }
        state = State.STOPPED
        render()
    }

    private fun subscribe() {
        if (slot != 0) return
        slot = MapManager.nativeSubscribe(object : MapManager.StorageCallback {
            override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
                val failed = data.filter { it.countryId in ids && it.newStatus == CountryItem.STATUS_FAILED }
                if (failed.isNotEmpty()) {
                    state = State.FAILED
                    denied = failed.any { it.errorCode == CountryItem.ERROR_ACCESS_DENIED }
                }
                // Never unsubscribe inside the storage notification: Storage::NotifyStatusChanged is still walking
                // its observers (native crash at the end of the download, 17/12 replays). Finish on the next loop.
                if (ids.all { MapManager.nativeHasLatestVersion(it) }) {
                    mainHandler.post { done() }
                } else {
                    render()
                }
            }

            override fun onProgress(countryId: String, progress: MapManager.Progress) {
                if (countryId in ids) render()
            }
        })
    }

    private fun unsubscribe() {
        if (slot != 0) MapManager.nativeUnsubscribe(slot)
        slot = 0
    }

    private fun done() {
        if (finished) return
        finished = true
        reminder?.get()?.dismiss()
        unsubscribe()
        if (dialog.isShowing) dialog.dismiss()
        RoutingController.get().checkAndBuildRoute()
    }

    private fun render() {
        if (silent && state == State.FAILED) {
            // The silent download failed: now the driver needs the sheet.
            silent = false
            show()
            return
        }
        if (silent) return
        val running = state == State.RUNNING
        bar.isVisible = state != State.ASK
        progress.isVisible = state != State.ASK
        if (state != State.ASK) renderProgress()
        main.setText(
            when (state) {
                State.ASK -> R.string.volt_maps_dl_start
                State.RUNNING -> R.string.volt_maps_dl_cancel
                else -> R.string.volt_maps_dl_resume
            },
        )
        main.setOnClickListener { if (running) stop() else start() }
        second.setText(if (state == State.ASK) R.string.volt_maps_dl_later else R.string.volt_maps_dl_close)
        second.setOnClickListener { dialog.dismiss() }
    }

    private fun renderProgress() {
        val (done, total) = MapManager.getOverallProgressBytes(ids).let { it[0] to it[1] }
        val ready = ids.count { MapManager.nativeHasLatestVersion(it) }
        val text = when {
            state == State.STOPPED -> activity.getString(R.string.volt_maps_dl_stopped)

            state == State.FAILED && denied -> activity.getString(
                ErrorCodeHelper.getErrorCodeStrRes(CountryItem.ERROR_ACCESS_DENIED),
            )

            state == State.FAILED -> activity.getString(R.string.volt_maps_dl_failed)

            // No byte count yet: say it starts, never a made-up percentage.
            total <= 0 -> activity.getString(R.string.volt_maps_dl_waiting)

            else -> {
                eta.add(System.currentTimeMillis(), done)
                val base = activity.getString(
                    R.string.volt_maps_dl_progress,
                    StringUtils.getFileSizeString(activity, done),
                    StringUtils.getFileSizeString(activity, total),
                    ready,
                    ids.size,
                )
                val left = eta.secondsLeft(total)?.let {
                    activity.getString(
                        R.string.volt_maps_dl_eta,
                        StringUtils.nativeFormatRoutingDuration(it.toInt().coerceAtLeast(MIN_SHOWN_S)),
                    )
                }
                listOfNotNull(base, left).joinToString(" · ")
            }
        }
        progress.text = text
        bar.isIndeterminate = total <= 0 && state == State.RUNNING
        if (total > 0) bar.setProgressCompat((done * PERCENT / total).toInt(), true)
    }

    companion object {
        private const val PERCENT = 100L
        private const val MIN_SHOWN_S = 60

        /**
         * Shows the sheet when a route needs maps that can be downloaded; false for any other routing error, which
         * keeps Organic Maps' dialog.
         */
        @JvmStatic
        fun showIfMapsMissing(activity: Activity, resultCode: Int, missing: Array<String>): Boolean {
            reminder?.get()?.dismiss()
            if (missing.isEmpty() || !ResultCodesHelper.isMoreMapsNeeded(resultCode)) return false
            if (!ResultCodesHelper.isDownloadable(resultCode, missing.size)) return false
            val size = MapManager.nativeGetRemainingDownloadSize(missing, true)
            // Same trip, a little more map (a charger just off the first corridor): no second sheet.
            if (consentFor != null && consentFor == destination() && size <= SILENT_MAX_BYTES) {
                val names = missing.joinToString(", ") { CountryItem.fill(it).name }
                Toast.makeText(
                    activity,
                    activity.getString(
                        R.string.volt_maps_dl_more,
                        names,
                        StringUtils.getFileSizeString(activity, size),
                    ),
                    Toast.LENGTH_LONG,
                ).show()
                VoltMapsDownload(activity, missing, silent = true).start()
                return true
            }
            VoltMapsDownload(activity, missing).show()
            return true
        }

        /** The reminder of maps still missing for the planned trip, at most one; weak, it holds its activity. */
        private var reminder: WeakReference<Snackbar>? = null

        private var reminderListens = false

        private fun remind(activity: Activity, ids: Array<String>) {
            if (activity.isFinishing || !RoutingController.get().isPlanning) return
            if (!reminderListens) {
                // A route built (maps downloaded elsewhere, another destination) or a guidance makes it obsolete.
                reminderListens = true
                RoutingController.get().addRouteBuiltListener { reminder?.get()?.dismiss() }
                RoutingController.get().addNavigationStateListener { reminder?.get()?.dismiss() }
            }
            if (ids.all { MapManager.nativeHasLatestVersion(it) }) return
            val root = activity.findViewById<View>(android.R.id.content) ?: return
            val names = ids.joinToString(", ") { CountryItem.fill(it).name }
            val size = StringUtils.getFileSizeString(activity, MapManager.nativeGetRemainingDownloadSize(ids, true))
            val bar = Snackbar.make(
                root,
                activity.getString(R.string.volt_maps_dl_pending, names, size),
                Snackbar.LENGTH_INDEFINITE,
            ).setAction(R.string.volt_maps_dl_pending_action) {
                // The trip may have changed since: show the sheet only for a planning still waiting for these maps.
                if (RoutingController.get().isPlanning) VoltMapsDownload(activity, ids).show()
            }
            reminder = WeakReference(bar)
            bar.show()
        }

        /** Destination whose maps the driver accepted to download, so a second request for it is not asked again. */
        private var consentFor: String? = null

        /** Up to this much more map for the same trip is downloaded without asking again. */
        private const val SILENT_MAX_BYTES = 200L * 1024 * 1024

        private fun destination(): String? = Framework.nativeGetRoutePoints().lastOrNull()
            ?.let { TripKey.place(it.mLat, it.mLon) }
    }
}
