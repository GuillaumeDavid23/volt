package fr.hexoria.volt.app.places

import android.view.View
import android.view.ViewTreeObserver
import app.organicmaps.R

/**
 * Alpha 4.5: the place card action bar grows with the font size (CTA on its own row from 130 %), so the peek
 * height and the space kept under the last row of the details follow its measured height, not the fixed 72dp
 * of upstream that hid the last row at 200 %.
 */
object VoltPlaceBarClearance {
    /** Height of the action row, without the system bar inset, or [fallback] before the bar is laid out. */
    @JvmStatic
    fun rowHeight(root: View, fallback: Int): Int {
        val row = root.findViewById<View>(R.id.pp_buttons_layout)?.findViewById<View>(R.id.container)
        return row?.height?.takeIf { it > 0 } ?: fallback
    }

    /** Sizes the end space of the details to the whole bar (inset included), so nothing scrolls under it. */
    @JvmStatic
    fun fitSpacer(details: View, barHeight: Int) {
        val spacer = details.findViewById<View>(R.id.volt_place_bar_spacer) ?: return
        val lp = spacer.layoutParams ?: return
        if (barHeight > 0 && lp.height != barHeight) {
            lp.height = barHeight
            spacer.layoutParams = lp
        }
    }

    /**
     * Keeps the end space of the details equal to the bar and calls [onRowResized] when the action row changes
     * height (font size, actions stacked). Listens while [root] is attached.
     */
    @JvmStatic
    fun watch(root: View, details: View, onRowResized: Runnable) {
        var lastRow = -1
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val bar = root.findViewById<View>(R.id.pp_buttons_layout)
            if (bar == null || !bar.isShown) return@OnGlobalLayoutListener
            fitSpacer(details, bar.height)
            val row = rowHeight(root, 0)
            if (row > 0 && row != lastRow) {
                lastRow = row
                onRowResized.run()
            }
        }
        root.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnGlobalLayoutListener(listener)

                override fun onViewDetachedFromWindow(v: View) =
                    v.viewTreeObserver.removeOnGlobalLayoutListener(listener)
            },
        )
        if (root.isAttachedToWindow) root.viewTreeObserver.addOnGlobalLayoutListener(listener)
    }
}
