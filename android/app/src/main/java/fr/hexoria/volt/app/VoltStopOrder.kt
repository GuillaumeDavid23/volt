package fr.hexoria.volt.app

import android.content.Context
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.RouteCorridor

/**
 * Puts stops where the route passes them. The core adds a stop after all the others unless « optimiser l'ordre » is
 * on, which it is not by default: a charge at km 40 of a trip through the driver's own stop at km 90 came after
 * it, and the route went back.
 */
internal object VoltStopOrder {
    class Placed(val point: MapObject, val routeKm: Double)

    /** Adds [stops] the driver chose, then builds the route once. False when it is full, said on screen. */
    fun addAndBuild(context: Context, stops: List<Placed>, corridor: RouteCorridor?): Boolean {
        val added = add(stops, corridor)
        if (added < stops.size) {
            Toast.makeText(context, R.string.routing_max_stops_reached, Toast.LENGTH_LONG).show()
        }
        if (added > 0) RoutingController.get().checkAndBuildRoute()
        return added == stops.size
    }

    /** The charges of a plan; without [corridor], in the plan's order after the stops already there. */
    fun addCharges(charges: List<Pair<ChargeStop, MapObject>>, corridor: RouteCorridor?): Int = if (corridor == null) {
        VoltAutoStops.addToRoute(charges.map { it.second })
    } else {
        add(charges.map { (stop, point) -> Placed(point, stop.stationOnRoute.routeKm) }, corridor)
    }

    /**
     * Adds [stops], given in route order along [corridor], a route through the stops already there. Nothing is built.
     * Returns how many the core took.
     */
    fun add(stops: List<Placed>, corridor: RouteCorridor?): Int {
        val points = Framework.nativeGetRoutePoints()
        val there = points.filter { it.mPointType == RouteMarkType.Intermediate }
        val km = if (points.firstOrNull()?.mPointType == RouteMarkType.Start) kmOf(there, corridor) else null
        val passed = there.count { it.mIsPassed }
        return stops.count { s ->
            val p = s.point
            val type = RouteMarkType.Intermediate
            val taken = Framework.nativeAddRoutePoint(p.title, p.subtitle, type, false, p.lat, p.lon, km == null)
            if (taken && km != null) {
                val at = km.count { it <= s.routeKm }
                // The departure is point 0; the new stop is the last one before the destination.
                if (at < km.size) Framework.nativeMoveRoutePoint(1 + passed + km.size, 1 + passed + at)
                km.add(at, s.routeKm)
            }
            taken
        }
    }

    /** Where the route passes the stops still ahead; null when one is not on it: the core places the new one. */
    private fun kmOf(there: List<RouteMarkData>, corridor: RouteCorridor?): MutableList<Double>? =
        corridor?.kmOfStops(there.filterNot { it.mIsPassed }.map { it.mLat to it.mLon })?.toMutableList()
}
