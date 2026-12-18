package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.view.View
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.RouteOverview

/**
 * « Vue d'ensemble » during guidance (Alpha 4.5): the route still to drive, north up, in the part of the map the
 * banner and the folded panel leave free. It leaves the follow mode like a drag of the map: the position button
 * brings the guidance view back, and the engine does so by itself after 20 s without touching the map (upstream
 * `kMaxNotFollowRoutingTimeSec`).
 */
object VoltNavOverview {
    /** @return false when there is no route ahead to show. */
    @JvmStatic
    fun show(activity: Activity): Boolean {
        if (!RoutingController.get().isNavigating) return false
        val here = MwmApplication.from(activity).locationHelper.savedLocation
            ?.let { doubleArrayOf(it.latitude, it.longitude) }
        val route = RouteOverview.remaining(
            Framework.nativeGetRouteEnergyProfile(),
            Framework.nativeGetRouteDistanceFromBeginM(),
            here,
        ) ?: return false
        val box = RouteOverview.framed(route, insets(activity.window.decorView))
        Framework.nativeStopLocationFollow()
        Framework.nativeShowLatLonRect(box.minLat, box.minLon, box.maxLat, box.maxLon)
        return true
    }

    /** What covers the map: the manoeuvre banner and the navigation panel at its folded height. */
    private fun insets(root: View): RouteOverview.Insets {
        val map = boxOf(root)
        val views = mutableListOf<RouteOverview.Box>()
        root.findViewById<View>(R.id.volt_nav_banner_card)?.takeIf { it.isShown }?.let { views += relative(it, map) }
        val header = root.findViewById<View>(R.id.line_frame)
        if (header != null && header.isShown && header.height > 0) {
            val navBar = root.findViewById<View>(R.id.nav_bottom_sheet_nav_bar)?.height ?: 0
            val panel = relative(header, map)
            // The sheet may still be folding: its resting place is the header right above the system bar.
            views += panel.copy(top = map.height() - header.height - navBar, bottom = map.height())
        }
        return RouteOverview.insets(map.width(), map.height(), views)
    }

    private fun relative(view: View, map: Rect): RouteOverview.Box {
        val box = boxOf(view)
        return RouteOverview.Box(box.left - map.left, box.top - map.top, box.right - map.left, box.bottom - map.top)
    }

    private fun boxOf(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }
}
