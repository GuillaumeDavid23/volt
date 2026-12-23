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

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val camera = PlanningCamera()
    private var activity: Activity? = null

    /** The panel at rest, in window pixels; null while it slides or is hidden. */
    private var panel: () -> Rect? = { null }
    private var fold: () -> Unit = {}
    private val measure = Runnable { onSettled() }

    /** Engine calls, replaced by JVM tests. */
    internal var showBox: (Bounds) -> Unit = {
        Framework.nativeShowLatLonRect(it.minLat, it.minLon, it.maxLat, it.maxLon)
    }
    internal var setFramedByApp: (Boolean) -> Unit = { Framework.nativeSetRouteFramedByApp(it) }
    internal var routeRect: () -> DoubleArray? = { Framework.nativeGetRouteRect() }

    @JvmStatic
    fun init() {
        val controller = RoutingController.get()
        controller.addRouteBuiltListener { onRouteBuilt() }
        controller.addNavigationStateListener { active -> if (active) camera.end() }
    }

    /**
     * The preparation panel exists: [restingPanel] gives its place, or null while it moves or is hidden; [foldPanel]
     * folds it when another trip takes the place of the one it shows.
     */
    @SuppressLint("ClickableViewAccessibility") // Only watches: the map handles its touches itself.
    fun attach(host: Activity, restingPanel: () -> Rect?, foldPanel: () -> Unit) {
        activity = host
        panel = restingPanel
        fold = foldPanel
        setFramedByApp(true)
        val config = ViewConfiguration.get(host)
        val gestures =
            PlanningCamera.Gestures(config.scaledTouchSlop.toFloat(), ViewConfiguration.getDoubleTapTimeout().toLong())
        host.findViewById<View>(R.id.map)?.setOnTouchListener { _, e ->
            val moved = when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> gestures.down(e.x, e.y, e.eventTime)
                MotionEvent.ACTION_MOVE -> gestures.move(e.x, e.y, e.pointerCount)
                else -> false
            }
            if (moved) camera.onMovedByDriver()
            false
        }
    }

    @JvmStatic
    fun detach(host: Activity) {
        if (activity !== host) return
        main.removeCallbacks(measure)
        host.findViewById<View>(R.id.map)?.setOnTouchListener(null)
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

    /** Zoom or position button. */
    @JvmStatic
    fun onMapButton() = camera.onMovedByDriver()

    /** The planning is closed without a guidance. */
    @JvmStatic
    fun onPlanningClosed() = camera.end()

    private fun onSettled() {
        val host = activity ?: return
        if (!RoutingController.get().isPlanning) return
        val covered = panel() ?: return
        VoltMapArea.of(host, listOf(covered))?.let { camera.onArea(it) }?.let(showBox)
    }

    private fun onRouteBuilt() {
        val controller = RoutingController.get()
        if (activity == null || !controller.isPlanning) return
        // They keep the engine's behaviour.
        if (controller.isFollowingTrack || controller.isRulerRouterType) return
        val line = routeRect() ?: return
        val points = Framework.nativeGetRoutePoints().filter { !it.mIsPassed }
        val start = points.firstOrNull { it.mPointType == RouteMarkType.Start }
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish }
        // From the current position, its small changes are not another trip.
        val ends = listOfNotNull(start?.takeIf { !it.mIsMyPosition }, finish)
        val trip = ends.map { it.mLat to it.mLon }
        val lats = points.map { it.mLat } + line[0] + line[2]
        val lons = points.map { it.mLon } + line[1] + line[3]
        if (camera.replaces(trip)) fold()
        camera.onRoute(trip, Bounds(lats.min(), lons.min(), lats.max(), lons.max()))?.let(showBox)
        // The panel takes the height of the new summary.
        onPanelChanged()
    }
}
