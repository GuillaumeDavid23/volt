package fr.hexoria.volt.app.maps

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.R
import app.organicmaps.downloader.ErrorCodeHelper
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.routing.ResultCodesHelper
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.ConnectionState
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.app.VoltStopChecks
import fr.hexoria.volt.app.VoltTripResume
import java.lang.ref.WeakReference

/**
 * The maps a trip needs, in one sheet instead of two dialogs in a row: which regions and how much, one button to
 * download and prepare the trip, then the real progress (bytes and regions, a time left only when the rate is
 * steady), stop and resume. Regions already downloaded are kept when the download stops; the trip is prepared as
 * soon as the last one is there, the sheet closed or not. The download itself is a [MapsJob]: this is only its screen.
 */
class VoltMapsDownload private constructor(private val activity: Activity, private val job: MapsJob) {
    private val dialog = BottomSheetDialog(activity)
    private val view: View = LayoutInflater.from(activity).inflate(R.layout.volt_maps_download, null)
    private val bar = view.findViewById<LinearProgressIndicator>(R.id.volt_maps_dl_bar)
    private val progress = view.findViewById<TextView>(R.id.volt_maps_dl_progress)
    private val main = view.findViewById<MaterialButton>(R.id.volt_maps_dl_main)
    private val second = view.findViewById<MaterialButton>(R.id.volt_maps_dl_second)

    private fun show() {
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        view.findViewById<TextView>(R.id.volt_maps_dl_what).text = activity.resources.getQuantityString(
            R.plurals.volt_maps_dl_regions,
            job.ids.size,
            job.ids.size,
            sizeOf(activity, job.ids),
        ) + " : " + namesOf(job.ids)
        dialog.setOnDismissListener { onClosedByDriver() }
        // An open download that is not finished stays the driver's choice: no automatic route cancel here.
        render()
        dialog.show()
    }

    private fun onClosedByDriver() {
        sheet = null
        job.view = MapsJob.View.NONE
        if (job.state == MapsJob.State.RUNNING) {
            val later = if (job.waitingForWifi) R.string.volt_maps_dl_wifi_later else R.string.volt_maps_dl_background
            Toast.makeText(activity, later, Toast.LENGTH_LONG).show()
            return
        }
        // The maps were only for chargers: others are looked for. For the road itself the route stays unbuilt and Start
        // greyed, so say why and offer the download again (campaign 3: nothing explained it).
        if (job.isForTrip() && VoltStopChecks.withoutMaps(job.ids.toSet())) {
            forget(job)
            Toast.makeText(activity, R.string.volt_maps_dl_without, Toast.LENGTH_LONG).show()
        } else {
            remind(activity, job)
        }
    }

    /** Closes without it being the driver's answer: the screen goes away, or there is nothing more to download. */
    private fun close() {
        dialog.setOnDismissListener(null)
        dialog.dismiss()
    }

    private fun render() {
        val running = job.state == MapsJob.State.RUNNING && !job.waitingForWifi
        val asking = job.state == MapsJob.State.ASK
        bar.isVisible = !asking
        progress.isVisible = !asking
        if (!asking) renderProgress()
        main.setText(
            when {
                asking -> R.string.volt_maps_dl_start
                running -> R.string.volt_maps_dl_cancel
                else -> R.string.volt_maps_dl_resume
            },
        )
        main.setOnClickListener { if (running) job.stop() else accept(activity, job) }
        second.setText(if (asking) R.string.volt_maps_dl_later else R.string.volt_maps_dl_close)
        second.setOnClickListener { dialog.dismiss() }
    }

    private fun failure(): Int = when {
        job.denied -> ErrorCodeHelper.getErrorCodeStrRes(CountryItem.ERROR_ACCESS_DENIED)
        job.notWritten -> ErrorCodeHelper.getErrorCodeStrRes(CountryItem.ERROR_UNKNOWN)
        else -> R.string.volt_maps_dl_failed
    }

    private fun renderProgress() {
        val (done, total) = MapManager.getOverallProgressBytes(job.ids).let { it[0] to it[1] }
        val ready = job.ids.count { MapManager.nativeHasLatestVersion(it) }
        val text = when {
            job.state == MapsJob.State.STOPPED -> activity.getString(R.string.volt_maps_dl_stopped)

            job.waitingForWifi -> activity.getString(R.string.volt_maps_dl_wifi)

            job.state == MapsJob.State.FAILED -> activity.getString(failure())

            // No byte count yet: say it starts, never a made-up percentage.
            total <= 0 -> activity.getString(R.string.volt_maps_dl_waiting)

            else -> {
                job.eta.add(System.currentTimeMillis(), done)
                val base = activity.getString(
                    R.string.volt_maps_dl_progress,
                    StringUtils.getFileSizeString(activity, done),
                    StringUtils.getFileSizeString(activity, total),
                    ready,
                    job.ids.size,
                )
                val left = job.eta.secondsLeft(total)?.let {
                    activity.getString(
                        R.string.volt_maps_dl_eta,
                        StringUtils.nativeFormatRoutingDuration(it.toInt().coerceAtLeast(MIN_SHOWN_S)),
                    )
                }
                listOfNotNull(base, left).joinToString(" · ")
            }
        }
        progress.text = text
        bar.isIndeterminate = total <= 0 && job.state == MapsJob.State.RUNNING && !job.waitingForWifi
        if (total > 0) bar.setProgressCompat((done * PERCENT / total).toInt(), true)
    }

    companion object {
        private const val PERCENT = 100L
        private const val MIN_SHOWN_S = 60

        /** The maps the planned trip waits for, and what shows them on the present screen, if anything. */
        private var current: MapsJob? = null
        private var sheet: VoltMapsDownload? = null

        /** The reminder of maps still missing for the planned trip, at most one; weak, it holds its activity. */
        private var reminder: WeakReference<Snackbar>? = null

        /** The screen in front, to show a download that failed after its sheet was closed. */
        private var host: WeakReference<Activity>? = null

        private var listens = false

        /** Destination whose maps the driver accepted to download, so a second request for it is not asked again. */
        private var consentFor: String? = null

        /** Up to this much more map for the same trip is downloaded without asking again, never on mobile data. */
        private const val SILENT_MAX_BYTES = 200L * 1024 * 1024

        /**
         * Shows the sheet when a route needs maps that can be downloaded; false for any other routing error, which
         * keeps Organic Maps' dialog.
         */
        @JvmStatic
        fun showIfMapsMissing(activity: Activity, resultCode: Int, missing: Array<String>): Boolean {
            reminder?.get()?.dismiss()
            if (missing.isEmpty() || !ResultCodesHelper.isMoreMapsNeeded(resultCode)) return false
            if (!ResultCodesHelper.isDownloadable(resultCode, missing.size)) return false
            host = WeakReference(activity)
            current?.let { known ->
                // Asked again for what is already coming: its progress, not a second question.
                if (known.isForTrip() && known.ids.toSet() == missing.toSet()) {
                    open(activity, known)
                    return true
                }
                forget(known)
                VoltTripResume.saveRoute() // not the points of the trip given up
            }
            val job = MapsJob(missing, MapsJob.destination(), ::onChanged, ::onDone)
            if (VoltOfflineDownload.brings(missing.toSet())) {
                job.follow()
                open(activity, job)
                VoltTripResume.saveRoute()
                return true
            }
            // Same trip, a little more map (a charger just off the first corridor): no second sheet.
            val size = MapManager.nativeGetRemainingDownloadSize(missing, true)
            val accepted = consentFor != null && consentFor == job.destination
            if (accepted && size <= SILENT_MAX_BYTES && !ConnectionState.INSTANCE.isMobileConnected) {
                val text = activity.getString(R.string.volt_maps_dl_more, namesOf(missing), sizeOf(activity, missing))
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
                current = job
                accept(activity, job)
            } else {
                open(activity, job)
            }
            return true
        }

        /** The planned trip has no route yet because its maps, accepted by the driver, are still coming. */
        fun bringsMapsOfTrip(): Boolean = current?.let {
            (it.state == MapsJob.State.RUNNING || it.state == MapsJob.State.FAILED) && it.isForTrip()
        } == true

        /** A screen is in front, maybe a new one (rotation, back from Android Auto): it shows what the last one did. */
        @JvmStatic
        fun onShown(activity: Activity) {
            val before = host?.get()
            host = WeakReference(activity)
            val job = current ?: return
            if (!job.isForTrip()) {
                // Closed or changed trip: the maps may still arrive, no route waits for them any more.
                if (job.state != MapsJob.State.RUNNING) forget(job)
                return
            }
            when (job.view) {
                MapsJob.View.SHEET -> if (sheet?.activity !== activity) open(activity, job)
                MapsJob.View.REMINDER -> if (before !== activity) remind(activity, job)
                MapsJob.View.NONE -> Unit
            }
        }

        private fun open(activity: Activity, job: MapsJob) {
            sheet?.close()
            current = job
            job.view = MapsJob.View.SHEET
            val opened = VoltMapsDownload(activity, job)
            sheet = opened
            // Its screen goes away (rotation): the sheet with it, the download and the question stay.
            (activity as? LifecycleOwner)?.lifecycle?.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) {
                        if (sheet !== opened) return
                        opened.close()
                        sheet = null
                    }
                },
            )
            opened.show()
        }

        private fun accept(activity: Activity, job: MapsJob) {
            // Asks about mobile data when it was not accepted yet, and says when the storage is full.
            MapManagerHelper.warnOn3g(activity, MapManager.nativeGetRemainingDownloadSize(job.ids, true)) {
                if (job !== current) return@warnOn3g
                consentFor = job.destination
                job.start(activity)
                VoltTripResume.saveRoute()
            }
        }

        private fun onChanged(job: MapsJob) {
            if (job !== current) return
            if (job.state == MapsJob.State.RUNNING && job.view == MapsJob.View.REMINDER) {
                job.view = MapsJob.View.NONE
                reminder?.get()?.dismiss()
            }
            val shown = sheet
            val waits = job.takeWaitNews()
            when {
                shown != null -> shown.render()

                // Failed or waiting out of sight: the driver is needed, on this screen or the next one shown.
                (job.state == MapsJob.State.FAILED || waits) && job.isForTrip() -> {
                    job.view = MapsJob.View.SHEET
                    host?.get()?.takeUnless { it.isFinishing || it.isDestroyed }?.let { open(it, job) }
                }
            }
        }

        private fun onDone(job: MapsJob) {
            if (job !== current) return
            val wanted = job.isForTrip()
            forget(job)
            if (wanted) RoutingController.get().checkAndBuildRoute()
        }

        private fun forget(job: MapsJob) {
            job.unsubscribe()
            if (job !== current) return
            current = null
            reminder?.get()?.dismiss()
            sheet?.close()
            sheet = null
        }

        /** Tests share one process. */
        internal fun resetForTests() {
            current?.let(::forget)
            consentFor = null
        }

        private fun remind(activity: Activity, job: MapsJob) {
            if (activity.isFinishing || !RoutingController.get().isPlanning) return
            if (!listens) {
                // A route built (maps downloaded elsewhere, another destination) or a guidance makes it obsolete.
                listens = true
                val obsolete = {
                    current?.takeIf { it.state != MapsJob.State.RUNNING }?.let(::forget)
                    Unit
                }
                RoutingController.get().addRouteBuiltListener { obsolete() }
                RoutingController.get().addNavigationStateListener { obsolete() }
            }
            if (job.ids.all { MapManager.nativeHasLatestVersion(it) }) return
            val root = activity.findViewById<View>(android.R.id.content) ?: return
            job.view = MapsJob.View.REMINDER
            val bar = Snackbar.make(
                root,
                activity.getString(R.string.volt_maps_dl_pending, namesOf(job.ids), sizeOf(activity, job.ids)),
                Snackbar.LENGTH_INDEFINITE,
            ).setAction(R.string.volt_maps_dl_pending_action) {
                // The trip may have changed since: show the sheet only for a planning still waiting for these maps.
                if (job.isForTrip()) open(activity, job)
            }
            reminder = WeakReference(bar)
            bar.show()
        }

        private fun namesOf(ids: Array<String>) = ids.joinToString(", ") { CountryItem.fill(it).name }

        private fun sizeOf(activity: Activity, ids: Array<String>): String =
            StringUtils.getFileSizeString(activity, MapManager.nativeGetRemainingDownloadSize(ids, true))
    }
}
