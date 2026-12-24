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
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.util.StringUtils
import com.google.android.material.progressindicator.LinearProgressIndicator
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
        this.title.text = context.getString(title, v.percent)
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
        search.text = if (v.search == SearchPart.PARTIAL) {
            context.getString(R.string.volt_offline_search_partial, names(v.without))
        } else {
            context.getString(searchOf(v.search))
        }
        // The title already says that the connection is lost.
        search.isVisible = v.status != OfflineStatus.INTERRUPTED || v.search != SearchPart.UNREACHABLE
        val running = v.status == OfflineStatus.RUNNING
        main.isVisible = !done
        main.setText(if (running) R.string.volt_offline_pause else R.string.volt_offline_resume)
        main.setOnClickListener { if (running) VoltOfflineDownload.pause() else resume(v) }
        second.isVisible = !running
        val mapsReady = done || v.status == OfflineStatus.MAPS_READY
        second.setText(if (mapsReady) R.string.close else R.string.cancel)
    }

    private fun resume(v: OfflineView) {
        MapManagerHelper.warnOn3g(context, v.totalBytes - v.doneBytes) { VoltOfflineDownload.resume() }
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
            SearchPart.UNREACHABLE -> R.string.volt_offline_search_unreachable
        }
    }
}
