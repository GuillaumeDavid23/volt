package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.sdk.location.LocationState.FOLLOW
import app.organicmaps.sdk.location.LocationState.FOLLOW_AND_ROTATE
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.RouteOverview

/**
 * « Vue d'ensemble » during guidance (Alpha 4.5): the route still to drive, north up, in the part of the map the
 * banner and the folded panel leave free. It leaves the follow mode like a drag of the map: the position button
 * brings the guidance view back, and the engine does so by itself after 20 s without touching the map (upstream
 * `kMaxNotFollowRoutingTimeSec`). Until then it is fitted again when the screen turns or the banner changes size,
 * unless the driver moved the map.
 */
object VoltNavOverview {
    private val TOP_WIDGETS = listOf(R.id.volt_nav_banner_card, R.id.nav_speed_limit, R.id.lanes)

    /** The banner and the panel are laid out again in several steps after a rotation. */
    private const val SETTLE_MS = 250L

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var view: View? = null
    private var area: RouteOverview.Area? = null
    private val onLayout = ViewTreeObserver.OnGlobalLayoutListener { refitSoon() }
    private var refit: Runnable? = null

    /** Engine calls, replaced by JVM tests. */
    internal var routeAhead: (Activity) -> RouteOverview.Bounds? = ::remaining
    internal var showBox: (RouteOverview.Bounds) -> Unit = {
        Framework.nativeStopLocationFollow()
        Framework.nativeShowLatLonRect(it.minLat, it.minLon, it.maxLat, it.maxLon)
    }
    internal var following: () -> Boolean = {
        !Map.isEngineCreated() || LocationState.getMode().let { it == FOLLOW || it == FOLLOW_AND_ROTATE }
    }

    /** @return false when there is no route ahead to show. */
    @JvmStatic
    fun show(activity: Activity): Boolean {
        if (!RoutingController.get().isNavigating) return false
        val route = routeAhead(activity) ?: return false
        val free = VoltMapArea.of(activity, covers(activity.window.decorView)) ?: return false
        val box = RouteOverview.fitted(route, free) ?: return false
        showBox(box)
        watch(activity)
        area = free
        return true
    }

    /** The map is back on a new screen, after a rotation: the overview shown before is fitted to it. */
    @JvmStatic
    fun onMapResized(activity: Activity) {
        if (view == null) return
        area = null
        watch(activity)
        refitSoon()
    }

    private fun watch(activity: Activity) {
        val root = activity.window.decorView
        if (view === root) return
        end()
        view = root
        refit = Runnable { fitAgain(activity) }
        root.viewTreeObserver.addOnGlobalLayoutListener(onLayout)
        VoltPlanningCamera.watchMap(activity)
    }

    private fun refitSoon() {
        val run = refit ?: return
        main.removeCallbacks(run)
        main.postDelayed(run, SETTLE_MS)
    }

    private fun fitAgain(activity: Activity) {
        // Not shown any more: the guidance is over, or its own view is back.
        if (activity.isDestroyed) return
        if (!RoutingController.get().isNavigating || following()) return end()
        val free = VoltMapArea.of(activity, covers(activity.window.decorView)) ?: return
        if (free != area) show(activity)
    }

    /** Not shown any more, or the driver moved the map: it is no longer fitted by itself. */
    internal fun end() {
        refit?.let(main::removeCallbacks)
        refit = null
        area = null
        view?.viewTreeObserver?.removeOnGlobalLayoutListener(onLayout)
        view = null
    }

    private fun remaining(activity: Activity): RouteOverview.Bounds? {
        val here = MwmApplication.from(activity).locationHelper.savedLocation
            ?.let { doubleArrayOf(it.latitude, it.longitude) }
        return RouteOverview.remaining(
            Framework.nativeGetRouteEnergyProfile(),
            Framework.nativeGetRouteDistanceFromBeginM(),
            here,
        )
    }

    /** What covers the map: the banner, the speed, the lanes and the navigation panel at its folded height. */
    private fun covers(root: View): List<Rect> {
        val covers = mutableListOf<Rect>()
        for (id in TOP_WIDGETS) {
            root.findViewById<View>(id)?.takeIf { it.isShown && it.width > 0 }?.let { covers += VoltMapArea.box(it) }
        }
        val header = root.findViewById<View>(R.id.line_frame)
        if (header != null && header.isShown && header.height > 0) {
            val navBar = root.findViewById<View>(R.id.nav_bottom_sheet_nav_bar)?.height ?: 0
            // The sheet may still be folding: its resting place is the header right above the system bar.
            val bottom = VoltMapArea.box(root).bottom
            covers += VoltMapArea.box(header).apply {
                top = bottom - header.height - navBar
                this.bottom = bottom
            }
        }
        return covers
    }
}
