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
    private val TOP_WIDGETS = listOf(R.id.volt_nav_banner_card, R.id.nav_speed_limit, R.id.lanes)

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
        val box = VoltMapArea.of(activity, covers(activity.window.decorView))?.let {
            RouteOverview.fitted(route, it)
        } ?: return false
        Framework.nativeStopLocationFollow()
        Framework.nativeShowLatLonRect(box.minLat, box.minLon, box.maxLat, box.maxLon)
        return true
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
