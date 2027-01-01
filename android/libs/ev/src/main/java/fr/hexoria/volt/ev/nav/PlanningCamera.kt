package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.RouteOverview.Area
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import kotlin.math.abs
import kotlin.math.hypot

/**
 * When the map shows the whole trip while it is planned: at each built route, then again whenever the free part of
 * the map changes (panel folded, opened or resized, screen rotated). A map moved by the driver once the route is
 * asked for is never taken back for the same trip, even when a charging stop is added to it; another trip, or a new
 * preparation, frames again. Nothing is shown during guidance. The calls return the box to show, or null to leave the
 * camera alone.
 */
class PlanningCamera {
    private var trip: Any? = null
    private var route: Bounds? = null
    private var bubbles = false
    private var area: Area? = null
    private var movedByDriver = false

    /** The trip whose route is asked for and not built yet, and whether the driver moved the map since. */
    private var asked: Any? = null
    private var movedSinceAsked = false
    private var shown: Bounds? = null

    /** The route of [trip] is asked for: from now on the driver's gestures are about it. Asked again, they stay. */
    fun onRouteAsked(trip: Any) {
        if (trip == asked) return
        asked = trip
        movedSinceAsked = false
    }

    /**
     * A route of [trip] (its ends and its transport mode, any value with equals) is built; [bounds] holds its line,
     * its points and the other routes proposed, which come with duration [bubbles].
     */
    fun onRoute(trip: Any, bounds: Bounds, bubbles: Boolean = false): Bounds? {
        if (trip != this.trip) {
            this.trip = trip
            movedByDriver = trip == asked && movedSinceAsked
        }
        asked = null
        movedSinceAsked = false
        route = bounds
        this.bubbles = bubbles
        shown = null
        return show()
    }

    /** The map engine has a new view, after a rotation: what was shown in the former one no longer holds. */
    fun onNewView() {
        shown = null
        area = null
    }

    /** True when a route of [trip] would replace the one of another trip still planned. */
    fun replaces(trip: Any): Boolean = this.trip != null && trip != this.trip

    /** The panel is at rest over the map, or the map has another size. */
    fun onArea(area: Area): Bounds? {
        this.area = area
        return show()
    }

    /** The driver moved, zoomed or recentred the map. */
    fun onMovedByDriver() {
        if (route != null) movedByDriver = true
        if (asked != null) movedSinceAsked = true
    }

    /** The driver asks for the whole trip again: the map follows it as if it had never been moved by hand. */
    fun onWholeTripAsked(): Bounds? {
        movedByDriver = false
        movedSinceAsked = false
        shown = null
        return show()
    }

    /** The guidance starts or the planning is closed: the camera is no longer the overview's. */
    fun end() {
        trip = null
        route = null
        shown = null
        movedByDriver = false
        asked = null
        movedSinceAsked = false
    }

    private fun show(): Bounds? {
        val r = route ?: return null
        val a = area ?: return null
        if (movedByDriver) return null
        val box = RouteOverview.fitted(r, a, bubbles) ?: return null
        if (box == shown) return null
        shown = box
        return box
    }

    /** Tells a gesture that moves the map from a tap on it: a drag, a second finger, a double tap. */
    class Gestures(private val slopPx: Float, private val doubleTapMs: Long) {
        private var x = 0f
        private var y = 0f
        private var downMs = -1L

        /** @return true when this second tap may zoom the map. */
        fun down(x: Float, y: Float, timeMs: Long): Boolean {
            val double = downMs >= 0 && timeMs - downMs <= doubleTapMs &&
                abs(x - this.x) <= slopPx * DOUBLE_TAP_SLOPS && abs(y - this.y) <= slopPx * DOUBLE_TAP_SLOPS
            this.x = x
            this.y = y
            downMs = timeMs
            return double
        }

        /** @return true when the finger left the place it was put down at, or a second one is there. */
        fun move(x: Float, y: Float, pointers: Int): Boolean = pointers > 1 || hypot(x - this.x, y - this.y) > slopPx

        private companion object {
            const val DOUBLE_TAP_SLOPS = 6
        }
    }
}
