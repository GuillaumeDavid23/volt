package fr.hexoria.volt.app.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroupAdapter
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R

/**
 * Draws settings rows as rounded cards: the rows between two section headers share one card,
 * with hairline separators inside. Works on any PreferenceFragmentCompat without touching its rows.
 */
class VoltSettingsCards private constructor(fragment: PreferenceFragmentCompat) : RecyclerView.ItemDecoration() {
    private val res = fragment.resources
    private val inset = res.getDimensionPixelSize(R.dimen.volt_card_inset)

    /** Wide screens widen the inset (values-w720dp); section headers move by the same amount. */
    private val headerShift = inset - res.getDimensionPixelSize(R.dimen.volt_space_l)
    private val radius = res.getDimension(R.dimen.volt_radius_m)
    private val endSpace = res.getDimensionPixelSize(R.dimen.volt_space_xl)
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(fragment.requireContext(), R.color.volt_surface)
    }
    private val dividerPaint = Paint().apply {
        color = ContextCompat.getColor(fragment.requireContext(), R.color.volt_divider)
        strokeWidth = res.getDimension(R.dimen.volt_stroke)
    }
    private val path = Path()
    private val rect = RectF()

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        if (isHeader(parent, position) || isFree(parent, position)) {
            outRect.left = headerShift
            outRect.right = headerShift
            if (position == (parent.adapter?.itemCount ?: 0) - 1) outRect.bottom = endSpace
            return
        }
        outRect.left = inset
        outRect.right = inset
        if (position == 0) outRect.top = inset
        if (position == (parent.adapter?.itemCount ?: 0) - 1) outRect.bottom = endSpace
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            val position = parent.getChildAdapterPosition(child)
            if (position == RecyclerView.NO_POSITION || isHeader(parent, position) || isFree(parent, position)) continue
            val first = position == 0 || isHeader(parent, position - 1)
            val last = isLast(parent, position)
            val top = child.top + child.translationY
            val bottom = child.bottom + child.translationY
            rect.set(child.left.toFloat(), top, child.right.toFloat(), bottom)
            val topRadius = if (first) radius else 0f
            val bottomRadius = if (last) radius else 0f
            path.reset()
            path.addRoundRect(
                rect,
                floatArrayOf(
                    topRadius,
                    topRadius,
                    topRadius,
                    topRadius,
                    bottomRadius,
                    bottomRadius,
                    bottomRadius,
                    bottomRadius,
                ),
                Path.Direction.CW,
            )
            canvas.drawPath(path, cardPaint)
            if (!last) {
                canvas.drawLine(
                    child.left + inset.toFloat(),
                    bottom,
                    child.right.toFloat(),
                    bottom,
                    dividerPaint,
                )
            }
        }
    }

    private fun isLast(parent: RecyclerView, position: Int): Boolean {
        val count = parent.adapter?.itemCount ?: 0
        return position == count - 1 || isHeader(parent, position + 1) || isFree(parent, position + 1)
    }

    /** Rows drawn without a card, like the map data attribution at the end of the hub. */
    private fun isFree(parent: RecyclerView, position: Int): Boolean {
        val adapter = parent.adapter as? PreferenceGroupAdapter ?: return false
        return adapter.getItem(position)?.key == VoltSettings.KEY_ATTRIBUTION
    }

    private fun isHeader(parent: RecyclerView, position: Int): Boolean {
        val adapter = parent.adapter as? PreferenceGroupAdapter ?: return false
        return adapter.getItem(position) is PreferenceCategory
    }

    companion object {
        @JvmStatic
        fun install(fragment: PreferenceFragmentCompat) {
            fragment.setDivider(null)
            val list = fragment.listView
            for (i in list.itemDecorationCount - 1 downTo 0) {
                if (list.getItemDecorationAt(i) is VoltSettingsCards) list.removeItemDecorationAt(i)
            }
            list.addItemDecoration(VoltSettingsCards(fragment))
        }
    }
}
