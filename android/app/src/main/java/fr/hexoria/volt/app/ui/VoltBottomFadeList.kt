package fr.hexoria.volt.app.ui

import android.content.Context
import android.util.AttributeSet
import androidx.recyclerview.widget.RecyclerView

/**
 * The list of the trip sheet: it fades under the bar of buttons below it only. A fade at the top as well washed out the
 * section title the sheet opens on (« Itinéraires, recharges comprises »).
 */
class VoltBottomFadeList @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    RecyclerView(context, attrs) {
    override fun getTopFadingEdgeStrength() = 0f
}
