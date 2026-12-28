package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.view.marginBottom
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import kotlin.math.max
import kotlin.math.min

/**
 * The planning sheet of an electric trip, folded by default on its essentials (volt_trip_compact) and « Start ». The
 * search, bookmarks and save actions are named rows of the opened sheet. Any other route keeps Organic Maps' sheet.
 *
 * @param destination where to, asked while the sheet is not an electric trip's, whose headline says it.
 * @param frame the sheet; [panel] the first row of its list (altitude_chart_panel); [bar] the buttons under it.
 */
class VoltCompactPanel(
    frame: View,
    private val panel: ViewGroup,
    private val bar: View,
    private val behavior: BottomSheetBehavior<View>,
    private val destination: (Context) -> String?,
) {
    private val compact: View = frame.findViewById(R.id.volt_trip_compact)
    private val attention: ViewGroup = compact.findViewById(R.id.volt_trip_attention)
    private val modes: View = frame.findViewById(R.id.routing_types_frame)
    private val first: View = compact.findViewById(R.id.volt_prep_first_slot)
    private val strip: View = compact.findViewById(R.id.volt_prep_strip_slot)
    private val question: View = compact.findViewById(R.id.volt_prep_question_slot)
    private val compare: View = compact.findViewById(R.id.volt_prep_compare_slot)
    private val sheet = modes.parent as ViewGroup
    private val list: View = frame.findViewById(R.id.manage_route_list)
    private val listPadding = list.paddingBottom
    private var modesShown = false

    init {
        // The sheet lets a finger scroll only the first view that scrolls in it, and drags itself for the others: this
        // one, above the list, kept the trip from being scrolled to its arrival. It counts only when it does scroll.
        attention.isNestedScrollingEnabled = false
        bar.findViewById<View>(R.id.volt_prep_open).setOnClickListener { open() }
        compact.setOnClickListener { open() }
        ACTIONS.forEach { (row, button) ->
            row(row)?.setOnClickListener {
                bar.findViewById<View>(button).run { if (isEnabled) performClick() }
            }
        }
    }

    /** Named rows are in the opened panel, « Enregistrer » in the part always shown. */
    private fun row(id: Int): View? = panel.findViewById(id) ?: compact.findViewById(id)

    private fun open() {
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
    }

    /** Whether the travel modes are offered in the panel: only for a trip that is not by car. */
    fun showModes(shown: Boolean) {
        modesShown = shown
        update()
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
        bindModesRow(on)
        modes.isVisible = modesShown || !on
        bar.findViewById<View>(R.id.volt_prep_tools).isVisible = !on
        endListAtBar(on)
        // The timeline of the opened panel says it; a low screen keeps its room for that timeline.
        val folded = behavior.state != BottomSheetBehavior.STATE_EXPANDED
        first.isVisible = folded
        val high = sheet.resources.configuration.screenHeightDp >= LOW_SCREEN_DP
        strip.isVisible = folded || high
        question.isVisible = folded || high
        // The routes themselves are in the opened panel; why there is no other one is still said.
        compare.isVisible = folded || !compact.findViewById<View>(R.id.volt_trip_compare).isEnabled
        bindOpen(on)
        ACTIONS.forEach { (row, button) ->
            val source = bar.findViewById<View>(button)
            row(row)?.run {
                isVisible = on && source.visibility == View.VISIBLE
                alpha = source.alpha
            }
        }
    }

    private fun bindOpen(on: Boolean) {
        val open = bar.findViewById<View>(R.id.volt_prep_open)
        when (behavior.state) {
            BottomSheetBehavior.STATE_COLLAPSED -> open.isVisible = on

            BottomSheetBehavior.STATE_EXPANDED -> open.isVisible = false

            // Moving: as it was, unless the trip is no longer an electric one.
            else -> if (!on) open.isVisible = false
        }
    }

    /** The close button of the usual sheet stays at its place, after the modes or the destination of a car trip. */
    private fun bindModesRow(on: Boolean) {
        val to = if (on || modesShown) null else destination(modes.context)
        modes.findViewById<View>(R.id.volt_plan_headline).isVisible = to != null
        modes.findViewById<TextView>(R.id.volt_plan_destination).text = to
        modes.findViewById<View>(R.id.volt_mode_track).visibility = when {
            modesShown -> View.VISIBLE
            to != null -> View.GONE
            else -> View.INVISIBLE
        }
    }

    /**
     * The list of an electric trip ends where the buttons start: its last row fades there, so it shows that more
     * follows. Behind the buttons, a row could stop exactly under « Start » and never be seen.
     */
    private fun endListAtBar(on: Boolean) {
        val margin = if (on) bar.height - bar.paddingBottom else 0
        val padding = if (margin > 0) 0 else listPadding
        if (list.paddingBottom != padding) list.updatePadding(bottom = padding)
        if (list.marginBottom != margin) list.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = margin }
    }

    /**
     * Height of the folded sheet, the system bar's aside; null for a route without the compact part. A question too
     * high for [available] (landscape) scrolls above the buttons.
     */
    fun peekHeight(available: Int): Int? {
        if (!compact.isVisible || compact.height == 0) return null
        val buttons = bar.height
        val shown = attention.getChildAt(0).measuredHeight
        // Hidden while the panel is open, they are back as soon as it folds.
        val folded = shown + listOf(first, strip, question, compare).filterNot { it.isVisible }.sumOf { it.height }
        val headline = compact.bottom - attention.height
        val room = if (available > 0) max(available - headline - buttons, 0) else Int.MAX_VALUE
        val height = if (shown > room) room else ViewGroup.LayoutParams.WRAP_CONTENT
        attention.isNestedScrollingEnabled = shown > room
        if (attention.layoutParams.height != height) attention.updateLayoutParams { this.height = height }
        return headline + min(folded, room) + buttons - bar.paddingBottom
    }

    private companion object {
        const val LOW_SCREEN_DP = 480

        /** Named row of the opened panel, then the Organic Maps button that does it. */
        val ACTIONS = listOf(
            R.id.volt_prep_add_stop to R.id.routing_btn_search,
            R.id.volt_prep_places to R.id.routing_btn_bookmarks,
            R.id.volt_prep_save to R.id.btn__save,
        )
    }
}
