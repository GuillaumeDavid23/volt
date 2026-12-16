package fr.hexoria.volt.ev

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
                chunks.add(RouteSegment(lengthKm, speed.coerceIn(MIN_SPEED_KMH, MAX_SPEED_KMH), climb))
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
     * Km left to drive before the route point closest to ([lat], [lon]), given [remainingKm] to the destination
     * on this same route. Null when that point is more than one sample behind: it was already passed.
     */
    fun kmAhead(lat: Double, lon: Double, remainingKm: Double): Double? {
        val closest = marks.minBy { Geo.distanceKm(it.lat, it.lon, lat, lon) }
        val ahead = closest.km - (lengthKm - remainingKm)
        return if (ahead < -chunkKm) null else ahead.coerceAtLeast(0.0)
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
