package fr.hexoria.volt.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup

/**
 * Alpha 4.5.1: first line of the guidance panel, three children: the arrival time, the remaining time and distance
 * (with the charging time included under them), the « more » button. On one line when the remaining time and
 * distance fit there; otherwise the arrival time and the button stay on the first line and the figures take the
 * full width under them, instead of being squeezed and cut (« 612k » at 200 % font on a 320 dp phone).
 */
class VoltNavNumbersLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ViewGroup(context, attrs) {
    /** True while the figures are under the arrival time. */
    var stacked = false
        private set

    override fun generateLayoutParams(attrs: AttributeSet?): LayoutParams = MarginLayoutParams(context, attrs)

    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun checkLayoutParams(p: LayoutParams?): Boolean = p is MarginLayoutParams

    override fun generateLayoutParams(p: LayoutParams?): LayoutParams = MarginLayoutParams(p)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        check(childCount == CHILDREN) { "arrival, figures and button expected" }
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val room = width - paddingLeft - paddingRight
        val eta = getChildAt(0)
        val info = getChildAt(1)
        val more = getChildAt(2)
        val atMost = MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST)
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        eta.measure(atMost, free)
        more.measure(atMost, free)
        // The first line of the figures (time · distance) must fit whole; the note under it may wrap.
        val firstLine = (info as? ViewGroup)?.getChildAt(0) ?: info
        firstLine.measure(free, free)
        val beside = room - eta.measuredWidth - info.marginStart() - more.measuredWidth - more.marginStart()
        stacked = firstLine.measuredWidth > beside
        val infoWidth = if (stacked) room else beside
        info.measure(MeasureSpec.makeMeasureSpec(infoWidth.coerceAtLeast(0), MeasureSpec.EXACTLY), free)
        val top = maxOf(eta.measuredHeight, more.measuredHeight)
        val content = if (stacked) top + info.marginTop() + info.measuredHeight else maxOf(top, info.measuredHeight)
        val height = maxOf(content + paddingTop + paddingBottom, suggestedMinimumHeight)
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val eta = getChildAt(0)
        val info = getChildAt(1)
        val more = getChildAt(2)
        val inner = height - paddingTop - paddingBottom
        val firstLine = if (stacked) maxOf(eta.measuredHeight, more.measuredHeight) else inner
        place(eta, paddingLeft, paddingTop + (firstLine - eta.measuredHeight) / 2)
        place(more, width - paddingRight - more.measuredWidth, paddingTop + (firstLine - more.measuredHeight) / 2)
        if (stacked) {
            place(info, paddingLeft, paddingTop + firstLine + info.marginTop())
        } else {
            place(
                info,
                paddingLeft + eta.measuredWidth + info.marginStart(),
                paddingTop + (inner - info.measuredHeight) / 2,
            )
        }
    }

    /** Places [child] at [x] from the start edge, mirrored in right-to-left. */
    private fun place(child: View, x: Int, y: Int) {
        val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - x - child.measuredWidth else x
        child.layout(left, y, left + child.measuredWidth, y + child.measuredHeight)
    }

    private fun View.marginStart() = (layoutParams as? MarginLayoutParams)?.marginStart ?: 0

    private fun View.marginTop() = (layoutParams as? MarginLayoutParams)?.topMargin ?: 0

    private companion object {
        const val CHILDREN = 3
    }
}
