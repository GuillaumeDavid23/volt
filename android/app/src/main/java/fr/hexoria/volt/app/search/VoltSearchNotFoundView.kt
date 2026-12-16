package fr.hexoria.volt.app.search

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import fr.hexoria.volt.ev.search.SearchQueryRelaxer
import java.text.DateFormat
import java.util.Date

/**
 * Shown instead of an empty results list. Says honestly why a place can be missing from the offline maps
 * (OpenStreetMap data, maps of a given date) and offers what the user can still do.
 */
class VoltSearchNotFoundView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ScrollView(context, attrs) {
    interface Listener {
        fun onRetry(query: String)

        fun onDownloadMaps()

        fun onAddPlace()
    }

    var listener: Listener? = null

    private val body: TextView
    private val retry: MaterialButton
    private val addPlace: MaterialButton
    private var relaxedQuery: String? = null

    init {
        isFillViewport = true
        LayoutInflater.from(context).inflate(R.layout.volt_search_not_found, this, true)
        body = findViewById(R.id.volt_not_found_body)
        retry = findViewById(R.id.volt_not_found_retry)
        addPlace = findViewById(R.id.volt_not_found_add_place)
        retry.setOnClickListener { relaxedQuery?.let { listener?.onRetry(it) } }
        findViewById<MaterialButton>(R.id.volt_not_found_download).setOnClickListener { listener?.onDownloadMaps() }
        addPlace.setOnClickListener { listener?.onAddPlace() }
    }

    /**
     * Updates the view for [query]. [mapsDate] is the date of the offline maps, null when unknown.
     * [canAddPlace] is false during navigation, when the map editor must not open.
     */
    fun bind(query: String, mapsDate: Date?, canAddPlace: Boolean) {
        body.text = if (mapsDate != null) {
            val date = DateFormat.getDateInstance(DateFormat.LONG).format(mapsDate)
            context.getString(R.string.volt_search_not_found_body, date)
        } else {
            context.getString(R.string.volt_search_not_found_body_no_date)
        }
        relaxedQuery = SearchQueryRelaxer.relax(query)
        retry.isVisible = relaxedQuery != null
        relaxedQuery?.let { retry.text = context.getString(R.string.volt_search_not_found_retry, it) }
        addPlace.isVisible = canAddPlace
    }
}
