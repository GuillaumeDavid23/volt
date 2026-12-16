package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.RoutePoint
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * An event reported near the route: [routeM] is where it projects on the route, from the route start;
 * [offRouteM] how far from the route line it is.
 */
data class TrafficOnRoute(val event: TrafficEvent, val routeM: Double, val offRouteM: Double)

/**
 * Display-only placement of events along a route, by geometry alone (no graph matching). An event within
 * [corridorM] of the route line may be on a road that crosses it or on the other carriageway, so the result
 * is worded "reported near the route" and must never close a road or change a route (see [TrafficRoutingGate]).
 */
class TrafficAlongRoute(points: List<RoutePoint>, private val corridorM: Double = DEFAULT_CORRIDOR_M) {
    private val lat = DoubleArray(points.size) { points[it].lat }
    private val lon = DoubleArray(points.size) { points[it].lon }
    private val dist = DoubleArray(points.size) { points[it].distM }

    init {
        require(points.size >= 2) { "A route needs at least two points" }
    }

    /** Events active at [nowMs] near the route, sorted by position along it; inactive events are left out. */
    fun place(events: List<TrafficEvent>, nowMs: Long): List<TrafficOnRoute> = events.asSequence()
        .filter { it.validityAt(nowMs) != Validity.INACTIVE }
        .mapNotNull { event ->
            event.location.points.mapNotNull { project(it) }
                .filter { it.second <= corridorM }
                .minByOrNull { it.first }
                ?.let { TrafficOnRoute(event, it.first, it.second) }
        }
        .sortedBy { it.routeM }
        .toList()

    /** (position along the route, distance to it) of the closest point of the route line to [p]. */
    private fun project(p: GeoPoint): Pair<Double, Double>? {
        val kx = METERS_PER_DEG * cos(Math.toRadians(p.lat))
        var best: Pair<Double, Double>? = null
        for (i in 0 until lat.size - 1) {
            val ax = (lon[i] - p.lon) * kx
            val ay = (lat[i] - p.lat) * METERS_PER_DEG
            val bx = (lon[i + 1] - p.lon) * kx
            val by = (lat[i + 1] - p.lat) * METERS_PER_DEG
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val x = ax + t * dx
            val y = ay + t * dy
            val d = sqrt(x * x + y * y)
            if (best == null || d < best.second) best = dist[i] + t * (dist[i + 1] - dist[i]) to d
        }
        return best
    }

    companion object {
        const val DEFAULT_CORRIDOR_M = 100.0
        private const val METERS_PER_DEG = 111_320.0
    }
}
