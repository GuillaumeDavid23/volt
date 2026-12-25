package fr.hexoria.volt.app.search

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.search.DisplayedCategories
import app.organicmaps.sdk.search.PlacesPacks
import com.google.android.material.button.MaterialButton
import fr.hexoria.volt.ev.search.SearchDedup
import fr.hexoria.volt.ev.search.StreetOrTown
import java.util.concurrent.Executors

/**
 * Shown under the results when the query names a town (national index, `places-index-FR`) whose map is not on the
 * phone: "Hesdin-la-Forêt (62) is on the Pas-de-Calais map, not downloaded". The town is found without its map;
 * its shops and addresses need the map, which the button downloads.
 */
class VoltMissingMapBar @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private val text = TextView(context)
    private val download = MaterialButton(context)
    private var query: String? = null
    private var countryId: String? = null

    /** Called with the bar's height when it shows or hides, to keep the last results above it. */
    var onShown: ((Int) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = resources.getDimensionPixelSize(R.dimen.margin_base)
        setPadding(pad, pad / 2, pad / 2, pad / 2)
        // Volt colours, day and night: the app theme is Material Components, without the Material 3 container roles.
        setBackgroundColor(ContextCompat.getColor(context, R.color.volt_surface_high))
        text.setTextColor(ContextCompat.getColor(context, R.color.volt_on_surface))
        addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        download.setText(R.string.volt_a5_search_missing_map_download)
        addView(download, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        download.setOnClickListener {
            countryId?.let { id -> MapManagerHelper.warn3gAndDownload(context, id) { hide() } }
        }
        isVisible = false
        // The height is only known once laid out, and changes when the text wraps: report it each time.
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (isVisible && bottom - top != oldBottom - oldTop) onShown?.invoke(bottom - top)
        }
    }

    /** Looks the query up off the main thread; a newer query cancels the answer of an older one. */
    fun update(query: String?) {
        this.query = query
        if (query.isNullOrBlank() || isCategory(query)) {
            hide()
            return
        }
        WORKER.execute {
            val town = find(query)
            // Storage answers on the main thread only (CHECK_THREAD_CHECKER aborts the app elsewhere).
            post { if (this.query == query) show(town?.let(::missing)) }
        }
    }

    /** « Gas » followed by a space is the fuel category the app itself types, not the town of Eure-et-Loir. */
    private fun isCategory(query: String): Boolean {
        if (!query.last().isWhitespace()) return false
        val names = categoryNames ?: DisplayedCategories.nativeGetKeys().mapNotNull { key ->
            @Suppress("DiscouragedApi")
            val id = resources.getIdentifier(key, "string", context.packageName)
            if (id == 0) null else context.getString(id).lowercase()
        }.plus(context.getString(R.string.volt_category_charging).lowercase()).toSet().also { categoryNames = it }
        return query.trim().lowercase() in names
    }

    private var categoryNames: Set<String>? = null

    private fun show(missing: Missing?) {
        if (missing == null) {
            hide()
            return
        }
        countryId = missing.countryId
        text.text = context.getString(R.string.volt_a5_search_missing_map, missing.town, missing.map)
        isVisible = true
        if (height > 0) onShown?.invoke(height)
    }

    private fun hide() {
        countryId = null
        if (!isVisible) return
        isVisible = false
        onShown?.invoke(0)
    }

    private data class Missing(val town: String, val countryId: String, val map: String)

    private data class Town(val name: String, val countryId: String)

    private companion object {
        val WORKER = Executors.newSingleThreadExecutor { r -> Thread(r, "VoltMissingMap") }

        /** Off the main thread: the national index and the country borders, never storage. */
        fun find(query: String): Town? {
            // The first town named that lies on a map decides: if its map is here (or coming), the search covers it.
            val town = PlacesPacks.nativeAreasEndingQuery(query, 3).asSequence()
                .map { it.split(PlacesPacks.FIELD_SEPARATOR) }
                // The whole name typed, article included: « hopital » asks for hospitals, not the town of L'Hôpital.
                .filter { f -> namesWholly(query, f[0]) }
                // « rue Saint-Gilles » is the street, not the town of the Gard.
                .filterNot { f -> StreetOrTown.namesAStreet(query, f[0]) }
                .mapNotNull { f ->
                    val lat = f.getOrNull(2)?.toDoubleOrNull()
                    val lon = f.getOrNull(3)?.toDoubleOrNull()
                    val id = if (lat != null && lon != null) MapManager.nativeFindCountry(lat, lon) else null
                    id?.let { f to it }
                }
                .firstOrNull() ?: return null
            val (f, id) = town
            return Town(if (f[1].isEmpty()) f[0] else "${f[0]} (${f[1]})", id)
        }

        private fun words(s: String) = SearchDedup.fold(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

        /** Every word of [name] is in [query]. */
        internal fun namesWholly(query: String, name: String): Boolean {
            val typed = words(query).toSet()
            return words(name).all { it in typed }
        }

        /** Main thread: the town's map, when it is neither on the phone nor coming. */
        fun missing(town: Town): Missing? {
            val status = MapManager.nativeGetStatus(town.countryId)
            if (status != CountryItem.STATUS_DOWNLOADABLE && status != CountryItem.STATUS_FAILED) return null
            return Missing(town.name, town.countryId, MapManager.nativeGetName(town.countryId))
        }
    }
}
