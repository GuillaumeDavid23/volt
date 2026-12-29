package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.RoutePoint
import kotlin.math.cos
import kotlin.math.sqrt

/** One speed of a counting station, as [MeasuredTraffic] needs it (also built for iOS, without the feed's model). */
data class StationSpeed(val siteId: String, val speedKmh: Double, val measuredAtMs: Long)

/**
 * A stretch of the route where a counting station measured the traffic: from [startM] to [endM] along the route
 * (metres from its start), at [measuredKmh] where the route expects [expectedKmh].
 *
 * [delayS] counts only a real slowdown ([MeasuredTraffic.SLOW_RATIO]); a station a little slower than the route
 * is not traffic, it is the trucks counted in the average or a speed the route model gets wrong.
 */
data class MeasuredStretch(
    val siteId: String,
    val roadRef: String?,
    val startM: Double,
    val endM: Double,
    val measuredKmh: Double,
    val expectedKmh: Double,
    val measuredAtMs: Long,
) {
    val lengthM: Double get() = endM - startM
    val slow: Boolean
        get() = measuredKmh < expectedKmh * MeasuredTraffic.SLOW_RATIO &&
            expectedKmh - measuredKmh >= MeasuredTraffic.SLOW_MIN_DROP_KMH

    /** Seconds lost on the measured length only: nothing is guessed before or after the station. */
    val delayS: Double
        get() = if (slow) lengthM / (measuredKmh / KMH_PER_MS) - lengthM / (expectedKmh / KMH_PER_MS) else 0.0

    private companion object {
        const val KMH_PER_MS = 3.6
    }
}

/**
 * What the speeds measured by the state's counting stations (DIR, Licence Ouverte 2.0) say of the route ahead.
 * They cover a part of the national roads only: [measuredKm] is that part, the rest of the route is unknown, never
 * « fluid ». [delayS] is added to the arrival time only for slowdowns reached within [MeasuredTraffic.ETA_HORIZON_S]:
 * a jam measured now says little of the traffic an hour later.
 */
data class MeasuredAhead(
    val stretches: List<MeasuredStretch>,
    val measuredKm: Double,
    val delayS: Long,
    val measuredAtMs: Long?,
) {
    val nextSlow: MeasuredStretch? get() = stretches.firstOrNull { it.slow }

    companion object {
        val NONE = MeasuredAhead(emptyList(), 0.0, 0, null)
    }
}

/**
 * Places measured speeds on a route by geometry: a station counts only when both ends of its measured section lie
 * within [corridorM] of the route, in the route's direction, with a length along the route close to the section's
 * own. A station on a crossing road, on the other carriageway (same ends, opposite order) or measured at one point
 * only is left out, because its speed would not be the one of this route.
 */
class MeasuredTraffic(private val points: List<RoutePoint>, private val corridorM: Double = CORRIDOR_M) {
    private val cosLat = cos(Math.toRadians(points.firstOrNull()?.lat ?: 0.0))

    init {
        require(points.size >= 2) { "A route needs at least two points" }
    }

    /** The measured stretches of the route, sorted along it; stale measurements are left out. */
    fun place(speeds: List<StationSpeed>, sites: Map<String, TrafficLocation>, nowMs: Long): List<MeasuredStretch> =
        speeds.asSequence()
            .filter { nowMs - it.measuredAtMs in -FUTURE_TOLERANCE_MS..MAX_AGE_MS }
            .mapNotNull { stretch(it, sites[it.siteId] ?: return@mapNotNull null) }
            .sortedBy { it.startM }
            .toList()

    /**
     * The stretches ahead of [passedM] still fresh at [nowMs], their measured length and the delay to add to the
     * arrival time.
     */
    fun ahead(stretches: List<MeasuredStretch>, passedM: Double, nowMs: Long): MeasuredAhead {
        val ahead = stretches.filter { it.endM > passedM && nowMs - it.measuredAtMs <= MAX_AGE_MS }
        if (ahead.isEmpty()) return MeasuredAhead.NONE
        var end = passedM
        var meters = 0.0
        for (s in ahead) {
            meters += (s.endM - maxOf(end, s.startM)).coerceAtLeast(0.0)
            end = maxOf(end, s.endM)
        }
        val nowS = timeAt(passedM)
        val delay = ahead.filter { it.slow && timeAt(it.startM) - nowS <= ETA_HORIZON_S }.sumOf { it.delayS }
        return MeasuredAhead(ahead, meters / M_PER_KM, delay.toLong(), ahead.maxOf { it.measuredAtMs })
    }

    private fun stretch(speed: StationSpeed, site: TrafficLocation): MeasuredStretch? {
        if (!site.isLinear || site.direction != EventDirection.ALONG) return null
        val (a, da) = project(site.points[0]) ?: return null
        val (b, db) = project(site.points[1]) ?: return null
        if (da > corridorM || db > corridorM || b - a < MIN_LENGTH_M) return null
        val straight = TrafficMatcher.distanceM(site.points[0], site.points[1])
        if (b - a > straight * MAX_DETOUR_RATIO) return null
        val seconds = timeAt(b) - timeAt(a)
        if (seconds <= 0.0) return null
        val expected = (b - a) / seconds * KMH_PER_MS
        return MeasuredStretch(speed.siteId, site.roadRef, a, b, speed.speedKmh, expected, speed.measuredAtMs)
    }

    /** Route time (s) at [m] metres, linear between the route points. */
    private fun timeAt(m: Double): Double {
        val i = points.indexOfFirst { it.distM >= m }
        if (i <= 0) return if (i == 0) points[0].timeS else points.last().timeS
        val p = points[i - 1]
        val q = points[i]
        val span = q.distM - p.distM
        return if (span <= 0.0) q.timeS else p.timeS + (q.timeS - p.timeS) * (m - p.distM) / span
    }

    /** (metres along the route, metres from it) of the closest point of the route line to [g]. */
    private fun project(g: GeoPoint): Pair<Double, Double>? {
        var best: Pair<Double, Double>? = null
        for (i in 0 until points.size - 1) {
            val p = points[i]
            val q = points[i + 1]
            val ax = (p.lon - g.lon) * cosLat * M_PER_DEG
            val ay = (p.lat - g.lat) * M_PER_DEG
            val bx = (q.lon - g.lon) * cosLat * M_PER_DEG
            val by = (q.lat - g.lat) * M_PER_DEG
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 > 0.0) (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0) else 0.0
            val x = ax + t * dx
            val y = ay + t * dy
            val off = sqrt(x * x + y * y)
            if (best == null || off < best.second) best = (p.distM + t * (q.distM - p.distM)) to off
        }
        return best
    }

    companion object {
        /** Slower than 60 % of the expected speed and by 20 km/h at least: a slowdown, not a model error. */
        const val SLOW_RATIO = 0.6
        const val SLOW_MIN_DROP_KMH = 20.0

        /** Slowdowns reached within 30 min change the arrival time; further ones are only shown. */
        const val ETA_HORIZON_S = 30 * 60

        /** The feed is renewed every 6 minutes; past 20 minutes a measurement no longer says the current traffic. */
        const val MAX_AGE_MS = 20 * 60_000L
        private const val FUTURE_TOLERANCE_MS = 5 * 60_000L
        private const val CORRIDOR_M = 40.0
        private const val MIN_LENGTH_M = 150.0
        private const val MAX_DETOUR_RATIO = 1.6
        private const val M_PER_DEG = 111_320.0
        private const val M_PER_KM = 1000.0
        private const val KMH_PER_MS = 3.6
    }
}
