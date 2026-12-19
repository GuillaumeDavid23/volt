package fr.hexoria.volt.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * Alpha 4.5.1: children side by side, the next one on a new line when it does not fit, never clipped (the remaining
 * time and distance of the guidance panel at 200 % font: « 612k » was cut). A child tagged android:tag="separator"
 * (a « · » between two values) is dropped where the line breaks, so no line starts or ends with it.
 */
class VoltFlowRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : ViewGroup(context, attrs) {
    /** Position of each shown child from the last measure: x, y, or x = -1 for a dropped separator. */
    private val placed = ArrayList<IntArray>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val mode = MeasureSpec.getMode(widthMeasureSpec)
        val max = if (mode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(widthMeasureSpec)
        val room = max - paddingLeft - paddingRight
        val childSpec = MeasureSpec.makeMeasureSpec(
            room.coerceAtLeast(0),
            if (mode == MeasureSpec.UNSPECIFIED) MeasureSpec.UNSPECIFIED else MeasureSpec.AT_MOST,
        )
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        shown.forEach { it.measure(childSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)) }
        val (widest, height) = place(shown, room)
        val width = if (mode == MeasureSpec.EXACTLY) max else widest + paddingLeft + paddingRight
        setMeasuredDimension(
            resolveSize(width, widthMeasureSpec),
            resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    /** Fills [placed] line by line within [room]; returns the widest line and the total height. */
    private fun place(shown: List<View>, room: Int): Pair<Int, Int> {
        placed.clear()
        var x = 0
        var y = 0
        var lineHeight = 0
        var widest = 0
        var breakNext = false
        var i = 0
        while (i < shown.size) {
            val child = shown[i]
            if (isSeparator(child)) {
                // Kept only when the value after it fits on the same line too.
                val next = shown.getOrNull(i + 1)
                val needed = child.measuredWidth + (next?.measuredWidth ?: 0)
                if (x == 0 || next == null || x + needed > room) {
                    placed.add(intArrayOf(-1, 0, 0))
                    // The value after a dropped separator starts the next line, never glued to the one before.
                    breakNext = x > 0
                    i++
                    continue
                }
            } else if (x > 0 && (breakNext || x + child.measuredWidth > room)) {
                y += lineHeight
                x = 0
                lineHeight = 0
            }
            breakNext = false
            placed.add(intArrayOf(x, y, 1))
            x += child.measuredWidth
            widest = maxOf(widest, x)
            lineHeight = maxOf(lineHeight, child.measuredHeight)
            i++
        }
        return widest to y + lineHeight
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val shown = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != View.GONE }
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        shown.forEachIndexed { i, child ->
            val at = placed.getOrNull(i)
            if (at == null || at[0] < 0) {
                child.layout(0, 0, 0, 0)
                return@forEachIndexed
            }
            val left = if (rtl) width - paddingRight - at[0] - child.measuredWidth else paddingLeft + at[0]
            val top = paddingTop + at[1]
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    private fun isSeparator(child: View) = child.tag == SEPARATOR_TAG

    private companion object {
        const val SEPARATOR_TAG = "separator"
    }
}
