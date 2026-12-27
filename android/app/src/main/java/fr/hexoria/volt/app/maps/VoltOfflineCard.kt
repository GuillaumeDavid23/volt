package fr.hexoria.volt.app.maps

import android.content.Context
import android.util.AttributeSet
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.downloader.R as DownloaderR
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.testers.VoltProfileActivity
import fr.hexoria.volt.app.testers.VoltTesterActivity
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.ev.packs.MapPart
import fr.hexoria.volt.ev.packs.OfflineRegion
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchPart

/**
 * The one progress of the maps and their search files ([VoltOfflineDownload]), for any screen that offers maps.
 * Hidden while there is no download.
 */
class VoltOfflineCard @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private val title: TextView
    private val bar: LinearProgressIndicator
    private val detail: TextView
    private val search: TextView
    private val regions: LinearLayout
    private val main: Button
    private val second: Button

    private val listener = VoltOfflineDownload.Listener { show(it) }

    init {
        orientation = VERTICAL
        inflate(context, R.layout.volt_offline_card, this)
        title = findViewById(R.id.volt_offline_title)
        bar = findViewById(R.id.volt_offline_bar)
        detail = findViewById(R.id.volt_offline_detail)
        search = findViewById(R.id.volt_offline_search)
        regions = findViewById(R.id.volt_offline_regions)
        main = findViewById(R.id.volt_offline_main)
        second = findViewById(R.id.volt_offline_second)
        isVisible = false
        // Side by side, the two buttons break their words with a very large font.
        if (resources.configuration.fontScale >= LARGE_FONT) {
            findViewById<LinearLayout>(R.id.volt_offline_buttons).orientation = VERTICAL
        }
        second.setOnClickListener { VoltOfflineDownload.forget() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        VoltOfflineDownload.addListener(listener)
    }

    override fun onDetachedFromWindow() {
        VoltOfflineDownload.removeListener(listener)
        super.onDetachedFromWindow()
    }

    internal fun show(v: OfflineView?) {
        isVisible = v != null
        if (v == null) return
        val done = v.status == OfflineStatus.READY
        // Without a detailed search everywhere, « everything » would say too much.
        val title = if (done && v.search != SearchPart.READY) R.string.volt_offline_ready_maps else titleOf(v.status)
        val held = when {
            v.status != OfflineStatus.INTERRUPTED -> title
            VoltOfflineDownload.waitingForWifi -> R.string.volt_offline_waiting_wifi
            v.noSpace -> R.string.volt_offline_no_space
            else -> title
        }
        this.title.text = if (v.notWritten) {
            context.getString(DownloaderR.string.volt_maps_write_failed)
        } else {
            context.getString(held, v.percent)
        }
        bar.isVisible = !done
        bar.setProgressCompat(v.percent, isLaidOut)
        detail.isVisible = !done
        detail.text = context.getString(
            R.string.volt_offline_detail,
            size(v.doneBytes),
            size(v.totalBytes),
            v.mapsReady,
            v.maps,
        )
        search.text = searchText(v)
        search.isVisible = v.search !in SAID_BY_REGION && when (v.search) {
            SearchPart.UNREACHABLE -> v.status != OfflineStatus.INTERRUPTED

            // the title says the connection is lost
            SearchPart.WAITING_WIFI -> v.status != OfflineStatus.RUNNING

            // no « Resume » to press yet
            else -> true
        }
        showRegions(v)
        showButtons(v, done)
    }

    private fun searchText(v: OfflineView): String = when (v.search) {
        SearchPart.PARTIAL -> context.getString(R.string.volt_offline_search_partial, names(v.without))
        SearchPart.DENIED -> context.getString(refusedText(context))
        else -> context.getString(searchOf(v.search))
    }

    private fun showButtons(v: OfflineView, done: Boolean) {
        val running = v.status == OfflineStatus.RUNNING
        // Nothing left to receive without an access: the one useful action is to get it.
        val refused = VoltTesters.whyRefused(context).takeIf {
            done && v.search == SearchPart.DENIED && VoltTesters.allowed
        }
        main.isVisible = !done || refused != null
        main.setText(
            when {
                refused != null -> accessAction(refused)
                running -> R.string.volt_offline_pause
                v.notWritten || v.noSpace -> R.string.volt_offline_retry
                else -> R.string.volt_offline_resume
            },
        )
        main.setOnClickListener {
            when {
                refused != null -> openAccess(refused)
                running -> VoltOfflineDownload.pause()
                else -> resume(v)
            }
        }
        second.isVisible = !running
        val mapsReady = done || v.status == OfflineStatus.MAPS_READY
        second.setText(if (mapsReady) R.string.close else R.string.cancel)
    }

    private fun openAccess(refused: VoltTesters.FilesAccess) = when (refused) {
        VoltTesters.FilesAccess.REFUSED -> VoltTesters.retryFiles(context.applicationContext)

        VoltTesters.FilesAccess.NONE -> context.startActivity(VoltTesterActivity.intent(context))

        // Opens on the recovery code.
        VoltTesters.FilesAccess.ENDED -> context.startActivity(VoltProfileActivity.intent(context))
    }

    /** Regions in the same state share a line, so that a long download stays short. */
    private fun showRegions(v: OfflineView) {
        val lines = v.regions.groupBy { stateOf(it) }
        while (regions.childCount > lines.size) regions.removeViewAt(lines.size)
        while (regions.childCount < lines.size) inflate(context, R.layout.volt_offline_region, regions)
        for ((i, line) in lines.entries.withIndex()) {
            val row = regions.getChildAt(i)
            val ids = line.value.map { it.id }.toSet()
            row.findViewById<TextView>(R.id.volt_offline_region_name).text = names(ids)
            row.findViewById<TextView>(R.id.volt_offline_region_state).setText(line.key)
            row.findViewById<Button>(R.id.volt_offline_region_resume).run {
                // Everything paused: the main button does it.
                isVisible = line.key == R.string.volt_offline_region_paused && v.status != OfflineStatus.PAUSED
                contentDescription = "$text ${names(ids)}"
                setOnClickListener { resume(v, ids) }
            }
        }
    }

    private fun resume(v: OfflineView, ids: Set<String>? = null) {
        val left = if (ids == null) {
            v.totalBytes - v.doneBytes
        } else {
            MapManager.nativeGetRemainingDownloadSize(ids.toTypedArray(), true)
        }
        MapManagerHelper.warnOn3g(context, left) { VoltOfflineDownload.resume(ids) }
    }

    private fun size(bytes: Long) = StringUtils.getFileSizeString(context, bytes)

    @StringRes
    private fun titleOf(status: OfflineStatus): Int = when (status) {
        OfflineStatus.RUNNING -> R.string.volt_offline_running
        OfflineStatus.PAUSED -> R.string.volt_offline_paused
        OfflineStatus.INTERRUPTED -> R.string.volt_offline_interrupted
        OfflineStatus.REFUSED -> R.string.volt_offline_refused
        OfflineStatus.MAPS_READY -> R.string.volt_offline_maps_ready
        OfflineStatus.READY -> R.string.volt_offline_ready
    }

    companion object {
        private const val LARGE_FONT = 1.5f

        /** Nothing to add to the state of each region. */
        private val SAID_BY_REGION = setOf(SearchPart.CHECKING, SearchPart.DOWNLOADING, SearchPart.READY)

        @StringRes
        fun stateOf(r: OfflineRegion): Int = when {
            r.paused && !r.done -> R.string.volt_offline_region_paused
            r.map == MapPart.INSTALLED -> installedOf(r.search)
            else -> missingOf(r.map)
        }

        @StringRes
        private fun accessAction(refused: VoltTesters.FilesAccess): Int = when (refused) {
            VoltTesters.FilesAccess.NONE -> R.string.volt_offline_invitation
            VoltTesters.FilesAccess.REFUSED -> R.string.volt_offline_retry
            VoltTesters.FilesAccess.ENDED -> R.string.volt_offline_recover
        }

        /** The server refused the detailed search: what this user can do about it. */
        @StringRes
        fun refusedText(context: Context): Int = when (VoltTesters.whyRefused(context)) {
            VoltTesters.FilesAccess.NONE -> R.string.volt_offline_search_denied
            VoltTesters.FilesAccess.REFUSED -> R.string.volt_offline_search_refused
            VoltTesters.FilesAccess.ENDED -> R.string.volt_offline_search_ended
        }

        /** The map is not on the phone: why. */
        @StringRes
        fun missingOf(part: MapPart): Int = when (part) {
            MapPart.ACTIVE -> R.string.volt_offline_region_map_active
            MapPart.NO_SPACE -> R.string.volt_offline_region_map_space
            MapPart.NOT_WRITTEN -> R.string.volt_offline_region_map_write
            MapPart.REFUSED -> R.string.volt_offline_region_map_denied
            else -> R.string.volt_offline_region_map_missing
        }

        /** The map is on the phone: what its detailed search is. */
        @StringRes
        fun installedOf(part: SearchPart): Int = when (part) {
            SearchPart.CHECKING -> R.string.volt_offline_region_checking
            SearchPart.DOWNLOADING -> R.string.volt_offline_region_downloading
            SearchPart.READY -> R.string.volt_offline_region_ready
            SearchPart.PARTIAL, SearchPart.NONE -> R.string.volt_offline_region_none
            SearchPart.WAITING_WIFI -> R.string.volt_offline_region_wifi
            SearchPart.NO_SPACE -> R.string.volt_offline_region_space
            SearchPart.DENIED -> R.string.volt_offline_region_denied
            SearchPart.NEEDS_UPDATE -> R.string.volt_offline_region_update
            SearchPart.AVAILABLE, SearchPart.UNREACHABLE -> R.string.volt_offline_region_left
        }

        fun names(regions: Set<String>): String = regions.map { MapManager.nativeGetName(it) }.sorted().joinToString()

        /** What the user is told about the detailed search of the regions. */
        @StringRes
        fun searchOf(part: SearchPart): Int = when (part) {
            SearchPart.CHECKING -> R.string.volt_offline_search_checking
            SearchPart.DOWNLOADING -> R.string.volt_offline_search_downloading
            SearchPart.READY -> R.string.volt_offline_search_ready
            SearchPart.PARTIAL -> R.string.volt_offline_search_partial
            SearchPart.NONE -> R.string.volt_offline_search_none
            SearchPart.WAITING_WIFI -> R.string.volt_offline_search_wifi
            SearchPart.NO_SPACE -> R.string.volt_offline_search_space
            SearchPart.DENIED -> R.string.volt_offline_search_denied
            SearchPart.NEEDS_UPDATE -> R.string.volt_offline_search_update
            SearchPart.AVAILABLE, SearchPart.UNREACHABLE -> R.string.volt_offline_search_unreachable
        }
    }
}
