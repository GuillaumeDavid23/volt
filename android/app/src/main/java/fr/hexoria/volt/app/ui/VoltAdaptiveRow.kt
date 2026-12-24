package fr.hexoria.volt.app.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.organicmaps.R

/**
 * Horizontal row that stacks its children when a text in it would break inside a word (narrow screens, large fonts):
 * « Itinérai/res » never shows, the row becomes a column instead. Children laid out with 0dp + weight take the full
 * width once stacked, wrap_content children keep their size. With app:voltStackOnEllipsis, a text cut with « … »
 * stacks the row too.
 */
class VoltAdaptiveRow @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {
    /** Horizontal geometry of each child, put back when the row is wide enough again. */
    private val saved = HashMap<View, LayoutParams>()
    private var deciding = false
    private var decidedWidth = -1
    private val gap = resources.getDimensionPixelSize(R.dimen.volt_space_s)

    private val stackOnEllipsis: Boolean

    init {
        orientation = HORIZONTAL
        val array = context.obtainStyledAttributes(attrs, R.styleable.VoltAdaptiveRow)
        stackOnEllipsis = array.getBoolean(R.styleable.VoltAdaptiveRow_voltStackOnEllipsis, false)
        array.recycle()
    }

    /**
     * A TextView whose new text keeps its height asks for no new layout: the row would keep a decision made for the
     * old text, and « Peug/eot » showed in 320 dp at 200 %. Each text change of a child makes the row decide again.
     */
    private val relayout = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

        override fun afterTextChanged(s: android.text.Editable?) = requestLayout()
    }

    override fun onViewAdded(child: View) {
        super.onViewAdded(child)
        (child as? TextView)?.addTextChangedListener(relayout)
    }

    override fun onViewRemoved(child: View) {
        super.onViewRemoved(child)
        (child as? TextView)?.removeTextChangedListener(relayout)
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
        unstack()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (breaksWord(this) || (stackOnEllipsis && ellipsized(this))) {
            stack()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
        decidedWidth = width
        deciding = false
    }

    private fun stack() {
        orientation = VERTICAL
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as LayoutParams
            saved[child] = LayoutParams(lp)
            if (lp.width == 0) lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.weight = 0f
            // The gap between neighbours becomes a vertical one; the column stays aligned on the start edge.
            if (i > 0) lp.topMargin = maxOf(lp.topMargin, lp.marginStart, gap)
            lp.marginStart = 0
            lp.marginEnd = 0
            // Already resolved for the layout direction: the measure reads left and right.
            lp.leftMargin = 0
            lp.rightMargin = 0
        }
    }

    private fun unstack() {
        if (orientation == HORIZONTAL) return
        orientation = HORIZONTAL
        for ((child, geometry) in saved) {
            val lp = child.layoutParams as? LayoutParams ?: continue
            lp.width = geometry.width
            lp.weight = geometry.weight
            lp.marginStart = geometry.marginStart
            lp.marginEnd = geometry.marginEnd
            lp.leftMargin = geometry.leftMargin
            lp.rightMargin = geometry.rightMargin
            lp.topMargin = geometry.topMargin
        }
        saved.clear()
    }

    companion object {
        /** True when a visible text of [view] wraps between two letters of one word. */
        @JvmStatic
        fun breaksWord(view: View): Boolean {
            if (view.visibility == View.GONE) return false
            if (view is TextView) return breaksWord(view)
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (breaksWord(view.getChildAt(i))) return true
                }
            }
            return false
        }

        /** True when a visible text of [view] is cut with an ellipsis. */
        @JvmStatic
        fun ellipsized(view: View): Boolean {
            if (view.visibility == View.GONE) return false
            if (view is TextView) {
                val layout = view.layout ?: return false
                return (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    if (ellipsized(view.getChildAt(i))) return true
                }
            }
            return false
        }

        private fun breaksWord(text: TextView): Boolean {
            val layout = text.layout ?: return false
            val chars = layout.text
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until chars.length && chars[end - 1].isLetterOrDigit() && chars[end].isLetterOrDigit()) {
                    return true
                }
            }
            return false
        }
    }
}
