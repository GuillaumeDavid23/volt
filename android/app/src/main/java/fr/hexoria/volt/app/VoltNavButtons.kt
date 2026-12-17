package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController

/**
 * Alpha 4: during guidance the map buttons sit right above the navigation panel as it really is (collapsed height,
 * system bar inset, landscape side panel), instead of a fixed 80sp margin that hid them behind a taller panel.
 * Checked on every layout pass: the panel grows and shrinks with its lines, and the buttons are re-inflated when
 * the layout mode changes.
 */
object VoltNavButtons {
    private val FRAMES = intArrayOf(R.id.map_buttons_inner_left, R.id.map_buttons_inner_right)

    @JvmStatic
    fun install(activity: Activity) {
        val decor = activity.window.decorView
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            if (RoutingController.get().isNavigating) follow(decor)
        }
    }

    /** Moves the map button columns above the collapsed panel; also used by the screenshot tests. */
    @JvmStatic
    fun follow(root: View) {
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        if (!header.isShown || header.height == 0) return
        val navBar = root.findViewById<View>(R.id.nav_bottom_sheet_nav_bar)?.height ?: 0
        val panel = boxOf(header)
        // Collapsed top edge: the sheet may be expanded or sliding, the buttons follow its resting place.
        val collapsedTop = boxOf(root).bottom - header.height - navBar
        FRAMES.forEach { id -> root.findViewById<View>(id)?.let { place(it, panel, collapsedTop) } }
    }

    private fun boxOf(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }

    private fun place(frame: View, panel: Rect, collapsedTop: Int) {
        val lp = frame.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val parent = frame.parent as? View ?: return
        val default = (frame.getTag(R.id.map_buttons_inner_left) as? Int)
            ?: lp.bottomMargin.also { frame.setTag(R.id.map_buttons_inner_left, it) }
        // Position without our own shift, so the result does not depend on the previous pass.
        val box = boxOf(frame).apply { offset(-frame.translationX.toInt(), 0) }
        val overlapsSideways = box.left < panel.right && box.right > panel.left
        val parentBox = boxOf(parent)
        var margin = default
        var shift = 0f
        if (overlapsSideways) {
            if (panel.width() < parentBox.width() * SIDE_PANEL_SHARE && box.left < panel.left + panel.width() / 2) {
                // Landscape side panel: there is no room above it on a phone, the column goes beside it.
                shift = (panel.right - box.left).toFloat()
            } else {
                margin = (parentBox.bottom - parent.paddingBottom - collapsedTop).coerceAtLeast(0)
            }
        }
        if (frame.translationX != shift) frame.translationX = shift
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            frame.layoutParams = lp
        }
    }

    private const val SIDE_PANEL_SHARE = 0.6
}
