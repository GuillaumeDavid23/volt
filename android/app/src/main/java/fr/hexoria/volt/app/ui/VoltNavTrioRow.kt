package fr.hexoria.volt.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.organicmaps.R

/**
 * Alpha 4.5.1: the guidance energy trio (now / next charge / arrival). Side by side cells when their texts fit; when
 * a text would be cut or broken inside a word (narrow phone, large fonts), one compact line per cell instead, level
 * then its label, with the levels aligned. Replaces the three tall stacked cards that took the whole screen at 200 %.
 *
 * Each child is a cell: a LinearLayout whose first child is the level (icon and value) and the second the labels
 * (a vertical LinearLayout).
 */
class VoltNavTrioRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    private val gap = resources.getDimensionPixelSize(R.dimen.volt_space_s)
    private val labelGap = resources.getDimensionPixelSize(R.dimen.volt_space_m)
    private val listGap = resources.getDimensionPixelSize(R.dimen.volt_space_xs)
    private val roomyPad = resources.getDimensionPixelSize(R.dimen.volt_space_s)
    private val tightPad = resources.getDimensionPixelSize(R.dimen.volt_space_xs)
    private var decidedWidth = -1
    private var deciding = false

    /** True while the cells are shown one per line. */
    var listed = false
        private set

    init {
        orientation = HORIZONTAL
    }

    override fun requestLayout() {
        if (!deciding) decidedWidth = -1
        super.requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (width == decidedWidth) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        deciding = true
        arrange(list = false)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (cells().any { cut(it) }) {
            arrange(list = true)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            // Levels in one column, labels in another.
            val widest = cells().maxOfOrNull { it.getChildAt(0).measuredWidth } ?: 0
            cells().forEach { it.getChildAt(0).minimumWidth = widest }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        decidedWidth = width
        deciding = false
    }

    private fun cells(): List<LinearLayout> = (0 until childCount).map { getChildAt(it) }
        .filter { it.visibility != View.GONE }
        .filterIsInstance<LinearLayout>()

    private fun arrange(list: Boolean) {
        listed = list
        orientation = if (list) VERTICAL else HORIZONTAL
        cells().forEachIndexed { i, cell ->
            val lp = cell.layoutParams as LayoutParams
            lp.width = if (list) ViewGroup.LayoutParams.MATCH_PARENT else 0
            lp.weight = if (list) 0f else 1f
            lp.marginStart = if (list || i == 0) 0 else gap
            lp.topMargin = if (list && i > 0) listGap else 0
            // The measure reads left and right: resolve the start margins now.
            lp.resolveLayoutDirection(layoutDirection)
            arrangeInside(cell, list)
        }
    }

    /** Level above its labels in a column, beside them in the list. */
    private fun arrangeInside(cell: LinearLayout, list: Boolean) {
        cell.orientation = if (list) HORIZONTAL else VERTICAL
        cell.gravity = if (list) Gravity.CENTER_VERTICAL else Gravity.NO_GRAVITY
        cell.getChildAt(0).minimumWidth = 0
        val labels = cell.getChildAt(1) as ViewGroup
        val texts = labels.layoutParams as LayoutParams
        texts.width = if (list) 0 else ViewGroup.LayoutParams.MATCH_PARENT
        texts.weight = if (list) 1f else 0f
        texts.marginStart = if (list) labelGap else 0
        texts.resolveLayoutDirection(layoutDirection)
        // Tighter padding in the list. Very large fonts: a name above its distance on one line, for the map's room.
        val pad = if (list) tightPad else roomyPad
        cell.setPaddingRelative(cell.paddingStart, pad, cell.paddingEnd, pad)
        val shown = (0 until labels.childCount).count { labels.getChildAt(it).visibility != View.GONE }
        val oneLine = list && resources.configuration.fontScale > LARGE_FONT
        (labels.getChildAt(0) as? TextView)?.takeIf { shown > 1 }?.maxLines = if (oneLine) 1 else 2
    }

    private companion object {
        const val LARGE_FONT = 1.3f

        /** A text of [view] is cut (clipped, ellipsized) or broken inside a word. */
        fun cut(view: View): Boolean {
            if (view.visibility == View.GONE) return false
            if (view is TextView) return cut(view)
            if (view is ViewGroup) return (0 until view.childCount).any { cut(view.getChildAt(it)) }
            return false
        }

        fun cut(text: TextView): Boolean {
            val layout = text.layout ?: return false
            val last = layout.lineCount - 1
            if (last < 0) return false
            val clipped = layout.getLineEnd(last) < layout.text.length
            val ellipsized = (0..last).any { layout.getEllipsisCount(it) > 0 }
            // Measured, not laid out yet: the room is the measured width.
            val room = text.measuredWidth - text.totalPaddingLeft - text.totalPaddingRight + 1
            val tooWide = (0..last).any { layout.getLineWidth(it) > room }
            return clipped || ellipsized || tooWide || VoltAdaptiveRow.breaksWord(text)
        }
    }
}
