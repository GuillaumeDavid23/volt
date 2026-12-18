package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.headingDeg
import kotlin.math.ceil

/** A route point as the router reports it: cumulative distance and time from the start, altitude if known. */
data class RoutePoint(
    val lat: Double,
    val lon: Double,
    val distM: Double,
    val timeS: Double,
    val altM: Double = Double.NaN,
)

/**
 * The route cut into ~[chunkKm] pieces: energy segments for the planner (speed from the router's own
 * per-segment times, climb from altitudes when the map has them) and sample points to find stations along it.
 */
class RouteCorridor(points: List<RoutePoint>, private val chunkKm: Double = 1.0) {
    private class Mark(val lat: Double, val lon: Double, val km: Double)

    private val marks = ArrayList<Mark>()
    private val chunks = ArrayList<RouteSegment>()

    val segments: List<RouteSegment> get() = chunks
    val lengthKm: Double get() = marks.lastOrNull()?.km ?: 0.0

    /** Whether the map gave altitudes: without them every climb is 0 and the prediction is wider. */
    var hasAltitudes: Boolean = false
        private set

    /** The segments still ahead with [remainingKm] to drive, the first one cut where the car is. */
    fun segmentsAhead(remainingKm: Double): List<RouteSegment> =
        fr.hexoria.volt.ev.charge.ChargeReplanner.remaining(chunks, (lengthKm - remainingKm).coerceAtLeast(0.0))

    init {
        require(points.size >= 2) { "A route needs at least two points" }
        val dense = densify(points)
        var start = dense.first()
        var startAlt = start.altM
        marks.add(Mark(start.lat, start.lon, 0.0))
        for (i in 1..dense.lastIndex) {
            val p = dense[i]
            val lengthKm = (p.distM - start.distM) / M_PER_KM
            if (lengthKm < chunkKm && i < dense.lastIndex) continue
            if (lengthKm > 0) {
                val seconds = p.timeS - start.timeS
                val speed = if (seconds > 0) lengthKm / seconds * S_PER_H else FALLBACK_SPEED_KMH
                val climb = if (startAlt.isFinite() && p.altM.isFinite()) p.altM - startAlt else 0.0
                if (p.altM.isFinite()) hasAltitudes = true
                chunks.add(
                    RouteSegment(
                        lengthKm,
                        speed.coerceIn(MIN_SPEED_KMH, MAX_SPEED_KMH),
                        climb,
                        headingDeg = headingDeg(start.lat, start.lon, p.lat, p.lon),
                        startS = start.timeS,
                        lat = start.lat,
                        lon = start.lon,
                    ),
                )
                marks.add(Mark(p.lat, p.lon, p.distM / M_PER_KM))
            }
            start = p
            if (p.altM.isFinite()) startAlt = p.altM
        }
    }

    /**
     * Stations within [corridorKm] of the route, each placed at its closest sample point. The detour is the
     * straight-line distance there and back times [roadFactor], since roads are not straight.
     */
    fun stationsAlong(
        provider: ChargingStationProvider,
        corridorKm: Double = 3.0,
        roadFactor: Double = 1.3,
    ): List<StationOnRoute> {
        val best = HashMap<String, Pair<Double, StationOnRoute>>()
        for (m in marks) {
            for (s in provider.stationsNear(m.lat, m.lon, corridorKm)) {
                val d = Geo.distanceKm(m.lat, m.lon, s.lat, s.lon)
                if (d < (best[s.id]?.first ?: Double.MAX_VALUE)) {
                    best[s.id] = d to StationOnRoute(s, m.km, 2 * d * roadFactor)
                }
            }
        }
        return best.values.map { it.second }.sortedBy { it.routeKm }
    }

    /**
     * Approximate km left to drive before the route reaches ([lat], [lon]), given [remainingKm] to the destination
     * on this same route. Geometric only: route samples every [chunkKm], the stop snapped to the closest sample
     * still ahead. When the route passes near the point more than once (loop, way back on a parallel road, both
     * carriageways of a motorway, U-turn to a service area on the other side), the passes within
     * [PASS_TOLERANCE_KM] of the closest one are compared: if they are more than [AMBIGUOUS_KM] apart along the
     * route, geometry cannot tell which one reaches the stop and the result is null rather than a possibly wrong
     * figure. Null too when no sample ahead comes within [OFF_ROUTE_KM]: the stop is behind. An exact figure needs
     * the router's own distance to each intermediate point.
     */
    fun kmAhead(lat: Double, lon: Double, remainingKm: Double): Double? {
        val travelled = lengthKm - remainingKm
        val ahead = marks.filter { it.km >= travelled - chunkKm }
        if (ahead.isEmpty()) return null
        val distances = ahead.map { Geo.distanceKm(it.lat, it.lon, lat, lon) }
        val closest = distances.min()
        // A stop is a route point: if no sample ahead comes near it, the route already went past it.
        if (closest > OFF_ROUTE_KM) return null
        val near = ahead.indices.filter { distances[it] <= closest + PASS_TOLERANCE_KM }
        // Consecutive near samples are one pass; a gap means the route went away and came back.
        val passStarts = near.filterIndexed { i, index -> i == 0 || index != near[i - 1] + 1 }
        val firstKm = ahead[passStarts.first()].km
        if (ahead[passStarts.last()].km - firstKm > AMBIGUOUS_KM) return null
        return (firstKm - travelled).coerceAtLeast(0.0)
    }

    /**
     * Distance from the start of the route to each of [points] (lat, lon), in route order: each point is searched
     * after the previous one, and the first pass near it wins, so a route that comes back near a stop later does not
     * move it. Null when a point is never within [OFF_ROUTE_KM] of the route.
     */
    fun kmOfStops(points: List<Pair<Double, Double>>): List<Double>? {
        val out = ArrayList<Double>(points.size)
        var from = 0
        for ((lat, lon) in points) {
            var bestIndex = -1
            var bestKm = Double.MAX_VALUE
            for (i in from until marks.size) {
                val d = Geo.distanceKm(marks[i].lat, marks[i].lon, lat, lon)
                if (d < bestKm) {
                    bestKm = d
                    bestIndex = i
                } else if (bestKm <= NEAR_KM && d > bestKm + LEFT_KM) {
                    break
                }
            }
            if (bestIndex < 0 || bestKm > OFF_ROUTE_KM) return null
            out += marks[bestIndex].km
            from = bestIndex
        }
        return out
    }

    /** Adds interpolated points so no gap exceeds [chunkKm]: long straight roads have few junctions. */
    private fun densify(points: List<RoutePoint>): List<RoutePoint> {
        val out = ArrayList<RoutePoint>(points.size)
        out.add(points.first())
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val steps = ceil((b.distM - a.distM) / M_PER_KM / chunkKm).toInt()
            for (s in 1 until steps) {
                val t = s.toDouble() / steps
                out.add(
                    RoutePoint(
                        a.lat + (b.lat - a.lat) * t,
                        a.lon + (b.lon - a.lon) * t,
                        a.distM + (b.distM - a.distM) * t,
                        a.timeS + (b.timeS - a.timeS) * t,
                        a.altM + (b.altM - a.altM) * t,
                    ),
                )
            }
            out.add(b)
        }
        return out
    }

    companion object {
        private const val M_PER_KM = 1000.0
        private const val S_PER_H = 3600.0
        private const val FALLBACK_SPEED_KMH = 50.0
        private const val MIN_SPEED_KMH = 5.0
        private const val MAX_SPEED_KMH = 200.0
        private const val STRIDE = 5
        private const val PASS_TOLERANCE_KM = 0.3
        private const val OFF_ROUTE_KM = 3.0
        private const val AMBIGUOUS_KM = 2.0
        private const val NEAR_KM = 0.3
        private const val LEFT_KM = 5.0

        /** Builds from the router's flat array: [lat, lon, distM, timeS, altM] per point. */
        @JvmStatic
        fun fromFlat(values: DoubleArray): RouteCorridor? {
            if (values.size < 2 * STRIDE) return null
            val points = (0 until values.size / STRIDE).map {
                val o = it * STRIDE
                RoutePoint(values[o], values[o + 1], values[o + 2], values[o + 3], values[o + 4])
            }
            return RouteCorridor(points)
        }
    }
}
