package fr.hexoria.volt.app.maps

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.routing.ResultCodesHelper
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.ev.maps.DownloadEta

/**
 * The maps a trip needs, in one sheet instead of two dialogs in a row: which regions and how much, one button to
 * download and prepare the trip, then the real progress (bytes and regions, a time left only when the rate is
 * steady), stop and resume. Regions already downloaded are kept when the download stops; the trip is prepared as
 * soon as the last one is there.
 */
class VoltMapsDownload private constructor(private val activity: Activity, private val ids: Array<String>) {
    private val dialog = BottomSheetDialog(activity)
    private val view: View = LayoutInflater.from(activity).inflate(R.layout.volt_maps_download, null)
    private val bar = view.findViewById<LinearProgressIndicator>(R.id.volt_maps_dl_bar)
    private val progress = view.findViewById<TextView>(R.id.volt_maps_dl_progress)
    private val main = view.findViewById<MaterialButton>(R.id.volt_maps_dl_main)
    private val second = view.findViewById<MaterialButton>(R.id.volt_maps_dl_second)
    private val eta = DownloadEta()
    private var slot = 0
    private var state = State.ASK

    private enum class State { ASK, RUNNING, STOPPED, FAILED }

    private fun show() {
        dialog.setContentView(view)
        val size = MapManager.nativeGetRemainingDownloadSize(ids, false)
        val names = ids.map { CountryItem.fill(it).name }
        view.findViewById<TextView>(R.id.volt_maps_dl_what).text = activity.resources.getQuantityString(
            R.plurals.volt_maps_dl_regions,
            ids.size,
            ids.size,
            StringUtils.getFileSizeString(activity, size),
        ) + " : " + names.joinToString(", ")
        dialog.setOnDismissListener { unsubscribe() }
        // An open download that is not finished stays the driver's choice: no automatic route cancel here.
        render()
        dialog.show()
    }

    private fun start() {
        eta.reset()
        MapManagerHelper.startDownload(activity, ids, false)
        state = State.RUNNING
        subscribe()
        render()
    }

    private fun stop() {
        ids.filterNot { MapManager.nativeHasLatestVersion(it) }.forEach { MapManager.cancel(it, false) }
        state = State.STOPPED
        render()
    }

    private fun subscribe() {
        if (slot != 0) return
        slot = MapManager.nativeSubscribe(object : MapManager.StorageCallback {
            override fun onStatusChanged(data: List<MapManager.StorageCallbackData>) {
                if (data.any { it.countryId in ids && it.newStatus == CountryItem.STATUS_FAILED }) {
                    state = State.FAILED
                }
                if (ids.all { MapManager.nativeHasLatestVersion(it) }) {
                    done()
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
        unsubscribe()
        dialog.dismiss()
        RoutingController.get().checkAndBuildRoute()
    }

    private fun render() {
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
            if (missing.isEmpty() || !ResultCodesHelper.isMoreMapsNeeded(resultCode)) return false
            if (!ResultCodesHelper.isDownloadable(resultCode, missing.size)) return false
            VoltMapsDownload(activity, missing).show()
            return true
        }
    }
}
