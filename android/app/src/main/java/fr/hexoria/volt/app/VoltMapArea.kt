package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.organicmaps.R
import fr.hexoria.volt.ev.nav.RouteOverview
import fr.hexoria.volt.ev.nav.RouteOverview.Box

/** Measures what the views leave of the map, for the camera computed in `libs/ev` (RouteOverview). */
object VoltMapArea {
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

    /** The view's place in its window, translations included. */
    fun box(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }
}
