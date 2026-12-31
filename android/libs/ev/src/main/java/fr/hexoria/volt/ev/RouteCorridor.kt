package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.headingDeg
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot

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

    /** The router's points (long stretches split at [chunkKm]) and, for each mark, its index among them. */
    private val dense: List<RoutePoint>
    private val markAt = ArrayList<Int>()

    val segments: List<RouteSegment> get() = chunks
    val lengthKm: Double get() = marks.lastOrNull()?.km ?: 0.0

    /** Whether the map gave altitudes for nearly all of the route: a climb left out counts for 0. */
    val hasAltitudes: Boolean get() = lengthKm > 0 && climbKnownKm >= lengthKm * ALTITUDES_SHARE
    private var climbKnownKm = 0.0

    /** The router's points from [fromKm] to [toKm], no two of them more than [chunkKm] apart. */
    fun pointsBetween(fromKm: Double, toKm: Double): List<RoutePoint> =
        dense.filter { it.distM >= fromKm * M_PER_KM && it.distM <= toKm * M_PER_KM }

    /** The segments still ahead with [remainingKm] to drive, the first one cut where the car is. */
    fun segmentsAhead(remainingKm: Double): List<RouteSegment> =
        fr.hexoria.volt.ev.charge.ChargeReplanner.remaining(chunks, (lengthKm - remainingKm).coerceAtLeast(0.0))

    init {
        require(points.size >= 2) { "A route needs at least two points" }
        dense = densify(points)
        var start = dense.first()
        var startAlt = start.altM
        marks.add(Mark(start.lat, start.lon, 0.0))
        markAt.add(0)
        for (i in 1..dense.lastIndex) {
            val p = dense[i]
            val lengthKm = (p.distM - start.distM) / M_PER_KM
            if (lengthKm < chunkKm && i < dense.lastIndex) continue
            if (lengthKm > 0) {
                val seconds = p.timeS - start.timeS
                val speed = if (seconds > 0) lengthKm / seconds * S_PER_H else FALLBACK_SPEED_KMH
                val known = startAlt.isFinite() && p.altM.isFinite()
                val climb = if (known) p.altM - startAlt else 0.0
                if (known) climbKnownKm += lengthKm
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
                markAt.add(i)
            }
            start = p
            if (p.altM.isFinite()) startAlt = p.altM
        }
    }

    /**
     * Stations within [corridorKm] of the route, each placed at its closest sample point. The detour is the
     * straight-line distance there and back times [roadFactor], since roads are not straight.
     *
     * A station a few metres off a fast road but on the side of the oncoming traffic ([drivesOnRight] tells which
     * side that is) is marked [StationOnRoute.farSide]: most often a service area of the other carriageway, which the
     * straight line shows at 0.1 km and the road at 20 to 80 km (D1 of the planner audit, Annecy and Royan).
     */
    fun stationsAlong(
        provider: ChargingStationProvider,
        corridorKm: Double = 3.0,
        roadFactor: Double = 1.3,
        drivesOnRight: Boolean = true,
    ): List<StationOnRoute> {
        val best = HashMap<String, Triple<Double, Int, ChargingStation>>()
        for ((k, m) in marks.withIndex()) {
            for (s in provider.stationsNear(m.lat, m.lon, corridorKm)) {
                val d = Geo.distanceKm(m.lat, m.lon, s.lat, s.lon)
                if (d < (best[s.id]?.first ?: Double.MAX_VALUE)) best[s.id] = Triple(d, k, s)
            }
        }
        return best.values.map { (d, k, s) ->
            val side = side(k, s.lat, s.lon, drivesOnRight)
            StationOnRoute(s, marks[k].km, 2 * d * roadFactor, side == Side.FAR, side != Side.OFF)
        }.sortedBy { it.routeKm }
    }

    /**
     * Whether ([lat], [lon]) lies within [FAR_SIDE_M] of the route near mark [k], on a stretch the router drives at
     * [FAST_ROAD_KMH] or more, on the left of travel where traffic drives on the right (the right otherwise). Measured
     * on the router's own points, not on the 1 km samples, whose chords cut curves by more than that distance.
     */
    private fun side(k: Int, lat: Double, lon: Double, drivesOnRight: Boolean): Side {
        val pass = closest(markAt[maxOf(0, k - 1)], markAt[minOf(markAt.lastIndex, k + 1)], lat, lon) ?: return Side.OFF
        return when {
            pass.kmh < FAST_ROAD_KMH || pass.offM > ACCESS_CHECK_M -> Side.OFF
            pass.offM <= FAR_SIDE_M && pass.left == drivesOnRight -> Side.FAR
            else -> Side.NEAR
        }
    }

    /** Where the route passes closest to a point: at [km], [offM] metres from it, driven there at [kmh]. */
    data class Pass(val km: Double, val offM: Double, val left: Boolean, val kmh: Double) {
        val onFastRoad: Boolean get() = kmh >= FAST_ROAD_KMH
    }

    /** The closest [Pass] of the whole route to ([lat], [lon]), measured on the router's own points. */
    fun closestPass(lat: Double, lon: Double): Pass? = closest(0, dense.lastIndex, lat, lon)

    private fun closest(from: Int, to: Int, lat: Double, lon: Double): Pass? {
        val cosLat = cos(Math.toRadians(lat))
        var best: Pass? = null
        for (i in from until to) {
            val a = dense[i]
            val b = dense[i + 1]
            val ax = (a.lon - lon) * M_PER_DEG * cosLat
            val ay = (a.lat - lat) * M_PER_DEG
            val dx = (b.lon - a.lon) * M_PER_DEG * cosLat
            val dy = (b.lat - a.lat) * M_PER_DEG
            val l2 = dx * dx + dy * dy
            val t = if (l2 > 0) (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0) else 0.0
            // A point given twice says nothing of the direction nor of the speed.
            val m = if (l2 > 0) hypot(ax + t * dx, ay + t * dy) else Double.MAX_VALUE
            if (m >= (best?.offM ?: Double.MAX_VALUE)) continue
            val dt = b.timeS - a.timeS
            best = Pass(
                km = (a.distM + t * (b.distM - a.distM)) / M_PER_KM,
                offM = m,
                // Cross product of the travel direction with the vector to the point: positive on the left.
                left = dx * -ay - dy * -ax > 0,
                kmh = if (dt > 0) (b.distM - a.distM) / dt * KMH_PER_MS else 0.0,
            )
        }
        return best
    }

    /** Where a station lies from a fast road of the route: not by one, by it, or on the oncoming side. */
    private enum class Side { OFF, NEAR, FAR }

    /**
     * Approximate km left to drive before the route reaches ([lat], [lon]), given [remainingKm] to the destination
     * on this same route. Geometric only: route samples every [chunkKm], the stop snapped to the closest sample
     * still ahead. When the route passes near the point more than once (loop, way back on a parallel road, both
     * carriageways of a motorway, U-turn to a service area on the other side), the passes within
     * [PASS_TOLERANCE_KM] of the closest one are compared: if they are more than [AMBIGUOUS_KM] apart along the
     * route, the router's own points tell them apart ([closestPassKm]), or the result is null rather than a possibly
     * wrong figure. Null too when no sample ahead comes within [OFF_ROUTE_KM]: the stop is behind. An exact figure
     * needs the router's own distance to each intermediate point.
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
        val passKm = if (ahead[passStarts.last()].km - firstKm > AMBIGUOUS_KM) {
            closestPassKm(lat, lon, travelled - chunkKm) ?: return null
        } else {
            firstKm
        }
        return (passKm - travelled).coerceAtLeast(0.0)
    }

    /**
     * Where the route, from [fromKm], passes clearly closest to ([lat], [lon]): it goes to its stops, and only near
     * them the other times. A charger off the road, reached and left by the same way, had no distance at all. Null
     * when two passes more than [AMBIGUOUS_KM] apart are as close, give or take [SAME_PASS_M].
     */
    private fun closestPassKm(lat: Double, lon: Double, fromKm: Double): Double? {
        val passes = (1..dense.lastIndex).filter { dense[it].distM >= fromKm * M_PER_KM }
            .map { passOf(dense[it - 1], dense[it], lat, lon) }
        val closest = passes.minOfOrNull { it.first } ?: return null
        val near = passes.filter { it.first <= closest + SAME_PASS_M }.map { it.second }
        return near.first().takeIf { near.last() - it <= AMBIGUOUS_KM }
    }

    /** The point of [a]–[b] closest to ([lat], [lon]): metres from it, and km from the start of the route. */
    private fun passOf(a: RoutePoint, b: RoutePoint, lat: Double, lon: Double): Pair<Double, Double> {
        val cosLat = cos(Math.toRadians(lat))
        val ax = (a.lon - lon) * M_PER_DEG * cosLat
        val ay = (a.lat - lat) * M_PER_DEG
        val dx = (b.lon - a.lon) * M_PER_DEG * cosLat
        val dy = (b.lat - a.lat) * M_PER_DEG
        val l2 = dx * dx + dy * dy
        val t = if (l2 > 0) (-(ax * dx + ay * dy) / l2).coerceIn(0.0, 1.0) else 0.0
        return hypot(ax + t * dx, ay + t * dy) to (a.distM + t * (b.distM - a.distM)) / M_PER_KM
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
        /** Borders and tunnels leave a few points without altitude; more than that is another prediction. */
        private const val ALTITUDES_SHARE = 0.9
        private const val M_PER_KM = 1000.0
        private const val S_PER_H = 3600.0
        private const val FALLBACK_SPEED_KMH = 50.0
        private const val MIN_SPEED_KMH = 5.0
        private const val MAX_SPEED_KMH = 200.0
        private const val STRIDE = 5
        private const val PASS_TOLERANCE_KM = 0.3
        private const val OFF_ROUTE_KM = 3.0
        private const val AMBIGUOUS_KM = 2.0
        private const val SAME_PASS_M = 25.0
        private const val NEAR_KM = 0.3
        private const val LEFT_KM = 5.0
        private const val M_PER_DEG = 111_195.0
        private const val KMH_PER_MS = 3.6

        /** A station this close to a fast road, on the side of the oncoming traffic, is suspected across it (D1). */
        private const val FAR_SIDE_M = 150.0

        /** A station this close to a fast road of the route gets its real access checked when the router can. */
        const val ACCESS_CHECK_M = 300.0
        private const val FAST_ROAD_KMH = 90.0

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
