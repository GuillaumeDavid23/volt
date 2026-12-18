package fr.hexoria.volt.app.ui

import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import app.organicmaps.R

/**
 * Map data attribution kept on the map (ODbL): "© OpenStreetMap · Organic Maps".
 * One tap opens About, where the full attribution and its links live.
 */
class VoltMapAttributionView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null) :
    AppCompatTextView(context, attrs) {
    init {
        setText(R.string.volt_fincarto_map_attribution)
        contentDescription = context.getString(R.string.volt_fincarto_map_attribution_description)
        setOnClickListener { context.startActivity(Intent(context, VoltAboutActivity::class.java)) }
    }
}
