package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.PlanningCamera
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds

/**
 * Shows the whole planned trip above or beside the preparation panel ([PlanningCamera] decides, [VoltMapArea]
 * measures). While the panel exists on the phone, the engine leaves the framing of a built route to it; on the car
 * display and on the other platforms the engine keeps its own.
 */
object VoltPlanningCamera {
    /** The panel's last layout and slide are over, and the map buttons have followed it. */
    private const val SETTLE_MS = 120L

    /** Index of the number of routes in [routeRect]. */
    private const val ROUTES = 4

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val camera = PlanningCamera()
    private var activity: Activity? = null

    /** The panel at rest, in window pixels; null while it slides or is hidden. */
    private var panel: () -> Rect? = { null }
    private var fold: () -> Unit = {}
    private val measure = Runnable { onSettled() }

    /** The planned route is read again before it is framed. */
    private var unread = false

    /** Engine calls, replaced by JVM tests. */
    internal var showBox: (Bounds) -> Unit = {
        Framework.nativeShowLatLonRect(it.minLat, it.minLon, it.maxLat, it.maxLon)
    }
    internal var setFramedByApp: (Boolean) -> Unit = { Framework.nativeSetRouteFramedByApp(it) }
    internal var routePoints: () -> Array<RouteMarkData> = { Framework.nativeGetRoutePoints() }
    internal var routeRect: () -> DoubleArray? = { Framework.nativeGetRouteRect() }

    @JvmStatic
    fun init() {
        val controller = RoutingController.get()
        controller.addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuildStarted() = onRouteAsked()

                override fun onRouteBuilt() = this@VoltPlanningCamera.onRouteBuilt()
            },
        )
        controller.addNavigationStateListener { active -> if (active) camera.end() }
    }

    /**
     * The preparation panel exists: [restingPanel] gives its place, or null while it moves or is hidden; [foldPanel]
     * folds it when another trip takes the place of the one it shows.
     */
    fun attach(host: Activity, restingPanel: () -> Rect?, foldPanel: () -> Unit) {
        activity = host
        panel = restingPanel
        fold = foldPanel
        setFramedByApp(true)
        // A new screen (rotation, font size): the map's view may not be the one framed before.
        camera.onNewView()
        // A route may have been built while no screen was there to frame it.
        unread = true
        watchMap(host)
        VoltRouteFailure.onPlanScreen(host)
    }

    /** Tells the planned trip's framing and the guidance's overview when the driver moves the map. */
    @SuppressLint("ClickableViewAccessibility") // Only watches: the map handles its touches itself.
    internal fun watchMap(host: Activity) {
        val config = ViewConfiguration.get(host)
        val gestures =
            PlanningCamera.Gestures(config.scaledTouchSlop.toFloat(), ViewConfiguration.getDoubleTapTimeout().toLong())
        host.findViewById<View>(R.id.map)?.setOnTouchListener { _, e ->
            val moved = when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> gestures.down(e.x, e.y, e.eventTime)
                MotionEvent.ACTION_MOVE -> gestures.move(e.x, e.y, e.pointerCount)
                else -> false
            }
            if (moved) onMapButton()
            false
        }
    }

    @JvmStatic
    fun detach(host: Activity) {
        if (activity !== host) return
        main.removeCallbacks(measure)
        activity = null
        panel = { null }
        fold = {}
        setFramedByApp(false)
    }

    /** The panel moved, changed size or came back: the trip is framed again once it is at rest. */
    @JvmStatic
    fun onPanelChanged() {
        if (activity == null) return
        main.removeCallbacks(measure)
        main.postDelayed(measure, SETTLE_MS)
    }

    /** The map's surface came back or has another size: a box shown before was fitted to the former one. */
    @JvmStatic
    fun onMapResized() {
        camera.onNewView()
        onPanelChanged()
    }

    /** The map was moved by hand, or with the zoom or position button. */
    @JvmStatic
    fun onMapButton() {
        camera.onMovedByDriver()
        VoltNavOverview.end()
    }

    /** « Voir tout le trajet »: start, route, stops and finish in the free part of the map, even after a gesture. */
    @JvmStatic
    fun showWholeTrip() {
        camera.onWholeTripAsked()?.let(showBox)
        // A panel that moved, or a route built, since the last framing.
        onPanelChanged()
    }

    /** The planning is closed without a guidance. */
    @JvmStatic
    fun onPlanningClosed() = camera.end()

    private fun onSettled() {
        val host = activity ?: return
        if (!RoutingController.get().isPlanning) return
        val covered = panel() ?: return
        if (unread) {
            // Still being built: framed once it is there.
            if (!RoutingController.get().isBuilt) return
            readRoute()
            if (unread) return
        }
        VoltMapArea.of(host, listOf(covered))?.let { camera.onArea(it) }?.let(showBox)
    }

    /** The driver may move the map before the first line is there: that view is kept too. */
    internal fun onRouteAsked() {
        if (RoutingController.get().isPlanning) camera.onRouteAsked(tripOf(routePoints().filter { !it.mIsPassed }))
    }

    /** What makes two routes the same trip to show. */
    private fun tripOf(points: List<RouteMarkData>): Any {
        val start = points.firstOrNull { it.mPointType == RouteMarkType.Start }
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish }
        // From the current position, its small changes are not another trip.
        val ends = listOfNotNull(start?.takeIf { !it.mIsMyPosition }, finish)
        // Another transport mode is another trip to show: its route, on the folded panel.
        return ends.map { it.mLat to it.mLon } to RoutingController.get().lastRouterType
    }

    private fun onRouteBuilt() {
        if (activity == null || !RoutingController.get().isPlanning) return
        readRoute()
        // The panel takes the height of the new summary.
        onPanelChanged()
    }

    /** Stays [unread] until the engine gives the route's shape: the former route is never framed in its place. */
    private fun readRoute() {
        unread = true
        val controller = RoutingController.get()
        // They keep the engine's behaviour.
        if (controller.isFollowingTrack || controller.isRulerRouterType) {
            unread = false
            return
        }
        val line = routeRect() ?: return
        unread = false
        val points = routePoints().filter { !it.mIsPassed }
        val trip = tripOf(points)
        val lats = points.map { it.mLat } + line[0] + line[2]
        val lons = points.map { it.mLon } + line[1] + line[3]
        if (camera.replaces(trip)) fold()
        val bounds = Bounds(lats.min(), lons.min(), lats.max(), lons.max())
        camera.onRoute(trip, bounds, bubbles = line[ROUTES] > 1)?.let(showBox)
    }
}
