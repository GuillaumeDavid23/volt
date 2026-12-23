package fr.hexoria.volt.app.ui

import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlin.math.max

/**
 * The planning sheet of an electric trip, folded by default on its essentials (volt_trip_compact) and « Start ». The
 * transport modes then go at the top of the list, and the search, bookmarks and save buttons show in the opened
 * sheet only. Any other route keeps Organic Maps' sheet.
 *
 * @param frame the sheet; [panel] the first row of its list (altitude_chart_panel); [bar] the buttons under it.
 */
class VoltCompactPanel(
    frame: View,
    private val panel: ViewGroup,
    private val bar: View,
    private val behavior: BottomSheetBehavior<View>,
) {
    private val compact: View = frame.findViewById(R.id.volt_trip_compact)
    private val attention: ViewGroup = compact.findViewById(R.id.volt_trip_attention)
    private val modes: View = frame.findViewById(R.id.routing_types_frame)
    private val sheet = modes.parent as ViewGroup

    init {
        bar.findViewById<View>(R.id.volt_prep_open).setOnClickListener { open() }
        compact.setOnClickListener { open() }
    }

    private fun open() {
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    /** Follows the trip shown and the sheet's state; to call whenever one of them changes. */
    fun update() {
        val on = compact.isVisible
        val home = if (on) panel else sheet
        if (modes.parent !== home) {
            (modes.parent as? ViewGroup)?.removeView(modes)
            home.addView(modes, if (on) 0 else sheet.indexOfChild(compact) + 1)
            // The compact part has its own.
            modes.findViewById<View>(R.id.back).isVisible = !on
        }
        when (behavior.state) {
            BottomSheetBehavior.STATE_COLLAPSED -> showTools(!on)

            BottomSheetBehavior.STATE_EXPANDED -> showTools(true)

            // Moving: as it was, unless the trip is no longer an electric one.
            else -> if (!on) showTools(true)
        }
    }

    private fun showTools(shown: Boolean) {
        bar.findViewById<View>(R.id.volt_prep_tools).isVisible = shown
        bar.findViewById<View>(R.id.volt_prep_open).isVisible = !shown
    }

    /**
     * Height of the folded sheet, the system bar's aside; null for a route without the compact part. A question too
     * high for [available] (landscape) scrolls above the buttons.
     */
    fun peekHeight(available: Int): Int? {
        if (!compact.isVisible || compact.height == 0) return null
        val buttons = bar.height
        val content = attention.getChildAt(0).measuredHeight
        val room = available - (compact.bottom - attention.height) - buttons
        val height = if (available > 0 && content > room) max(room, 0) else ViewGroup.LayoutParams.WRAP_CONTENT
        if (attention.layoutParams.height != height) attention.updateLayoutParams { this.height = height }
        return compact.bottom + buttons - bar.paddingBottom
    }
}
