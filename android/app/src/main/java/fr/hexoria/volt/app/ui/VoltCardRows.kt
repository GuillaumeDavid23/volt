package fr.hexoria.volt.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R

/** The rows between two headers of a list, drawn as one card with a hairline between them. */
class VoltCardRows(context: Context, private val headerType: Int) : RecyclerView.ItemDecoration() {
    private val card = ContextCompat.getDrawable(context, R.drawable.bg_volt_section)!!
    private val line = ContextCompat.getDrawable(context, R.drawable.volt_row_divider)!!
    private val side = context.resources.getDimensionPixelSize(R.dimen.volt_card_inset)
    private val end = context.resources.getDimensionPixelSize(R.dimen.volt_space_l)

    /** What a card that goes on past the edge of the screen is drawn beyond it: its corners stay out of sight. */
    private val beyond = context.resources.getDimensionPixelSize(R.dimen.volt_radius_l)

    override fun getItemOffsets(out: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        out.set(side, 0, side, if (parent.getChildAdapterPosition(view) == state.itemCount - 1) end else 0)
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val adapter = parent.adapter ?: return
        val rows = parent.children.map { it to parent.getChildAdapterPosition(it) }
            .filter { (_, at) -> at in 0 until adapter.itemCount && adapter.getItemViewType(at) != headerType }.toList()
        var top = 0
        rows.forEachIndexed { i, (view, at) ->
            val first = at == 0 || adapter.getItemViewType(at - 1) == headerType
            val last = at == adapter.itemCount - 1 || adapter.getItemViewType(at + 1) == headerType
            if (first) {
                top = view.y.toInt()
            } else if (i == 0) {
                top = view.y.toInt() - beyond
            }
            if (last || i == rows.lastIndex) {
                card.setBounds(view.left, top, view.right, view.y.toInt() + view.height + if (last) 0 else beyond)
                card.draw(canvas)
            }
        }
    }

    /** Over the rows: their touch effect would hide a line drawn under them. */
    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        val adapter = parent.adapter ?: return
        parent.children.filter { view ->
            val at = parent.getChildAdapterPosition(view)
            at in 1 until adapter.itemCount && (at - 1..at).none { adapter.getItemViewType(it) == headerType }
        }.forEach { view ->
            val y = view.y.toInt()
            line.setBounds(view.left, y, view.right, y + line.intrinsicHeight.coerceAtLeast(1))
            line.draw(canvas)
        }
    }
}
