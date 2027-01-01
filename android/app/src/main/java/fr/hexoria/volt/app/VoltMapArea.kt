package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import app.organicmaps.R
import fr.hexoria.volt.ev.nav.RouteOverview
import fr.hexoria.volt.ev.nav.RouteOverview.Box
import kotlin.math.max

/** Measures what the views leave of the map, for the camera computed in `libs/ev` (RouteOverview). */
object VoltMapArea {
    private const val SCRIM_SHARE = 1.25f
    private val BUTTONS =
        listOf(R.id.layers_button, R.id.zoom_buttons_container, R.id.volt_whole_trip, R.id.my_position)

    /** [panels] in window pixels. Null before the map is laid out. */
    fun of(activity: Activity, panels: List<Rect>): RouteOverview.Area? {
        val root = activity.window.decorView
        val map = root.findViewById<View>(R.id.map)?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val on = box(map)
        val bars = ViewCompat.getRootWindowInsets(root)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val full = box(root)
        val screen = Rect(
            full.left + (bars?.left ?: 0),
            full.top + (bars?.top ?: 0),
            full.right - (bars?.right ?: 0),
            full.bottom - (bars?.bottom ?: 0),
        )
        screen.intersect(on)
        fun relative(r: Rect) = Box(r.left - on.left, r.top - on.top, r.right - on.left, r.bottom - on.top)
        val buttons = BUTTONS.mapNotNull { id -> root.findViewById<View>(id)?.takeIf { it.isShown && it.width > 0 } }
        return RouteOverview.Area(
            width = map.width,
            height = map.height,
            screen = relative(screen),
            panels = panels.map(::relative),
            buttons = buttons.map { relative(box(it)) },
            density = root.resources.displayMetrics.density.toDouble(),
        )
    }

    /** The band behind the system status bar: a little taller than it, where it fades. None when it is hidden. */
    @JvmStatic
    fun statusScrim(activity: Activity, statusBar: Int) {
        val scrim = activity.findViewById<View>(R.id.volt_status_scrim) ?: return
        val height = (statusBar * SCRIM_SHARE).toInt()
        if (scrim.layoutParams.height != height) scrim.updateLayoutParams { this.height = height }
    }

    /**
     * Offset from the bottom for the engine's scale and credit: [offsetY], or more when the attribution of the map
     * (its pill, not its touch area) stands there. Guidance has no scale and its own attribution place.
     */
    @JvmStatic
    fun rulerOffset(activity: Activity, offsetY: Int): Int {
        val map = activity.findViewById<View>(R.id.map)?.takeIf { it.height > 0 } ?: return offsetY
        val credit = activity.findViewById<View>(R.id.volt_map_attribution)
            ?.takeIf { it.isShown && it.height > 0 } ?: return offsetY
        if (activity.findViewById<View>(R.id.navigation_frame)?.isShown == true) return offsetY
        val margin = activity.resources.getDimensionPixelSize(app.organicmaps.sdk.R.dimen.margin_ruler)
        val gap = activity.resources.getDimensionPixelSize(R.dimen.volt_space_xs)
        return max(offsetY, box(map).bottom - restingPill(credit).top - margin + gap)
    }

    /** Offset from the bottom of the car in guidance: [offsetY], or more to stay above the attribution. */
    @JvmStatic
    fun carOffset(activity: Activity, offsetY: Int): Int {
        val map = activity.findViewById<View>(R.id.map)?.takeIf { it.height > 0 } ?: return offsetY
        val credit = activity.findViewById<View>(R.id.volt_map_attribution)
            ?.takeIf { it.isShown && it.height > 0 } ?: return offsetY
        return max(offsetY, box(map).bottom - restingPill(credit).top)
    }

    /** Without the way it goes to stay above a panel. */
    private fun restingPill(credit: View): Rect = pill(credit).apply { offset(0, -credit.translationY.toInt()) }

    /** The visible part of the attribution [credit], in its window. */
    fun pill(credit: View): Rect =
        box(credit).apply { inset(0, credit.resources.getDimensionPixelSize(R.dimen.volt_attribution_pill_inset)) }

    /** The view's place in its window, translations included. */
    fun box(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }
}
