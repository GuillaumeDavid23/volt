package fr.hexoria.volt.ev.routing

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * How much of a route crosses the driver's strict avoid zones. The router crosses one only when no other route exists
 * (start, finish or a stop inside, or the zone cuts every road): the driver must then be told, never left to find it.
 */
object AvoidCrossing {
    /** Km of the polyline [lats]/[lons] inside each active strict zone of [zones], in their order; others left out. */
    fun strictKm(
        lats: DoubleArray,
        lons: DoubleArray,
        zones: List<AvoidZone>,
        nowMs: Long,
    ): List<Pair<AvoidZone, Double>> {
        require(lats.size == lons.size)
        return zones.filter { it.strict && it.isActive(nowMs) }.mapNotNull { z ->
            var m = 0.0
            for (i in 1 until lats.size) m += insideM(z, lats[i - 1], lons[i - 1], lats[i], lons[i])
            (m / M_PER_KM).takeIf { m >= MIN_REPORTED_M }?.let { z to it }
        }
    }

    /** Length of the segment inside the circle, on a local plane around its centre. */
    private fun insideM(z: AvoidZone, lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val kx = M_PER_DEG * cos(z.lat * PI / 180)
        val ax = (lon1 - z.lon) * kx
        val ay = (lat1 - z.lat) * M_PER_DEG
        val dx = (lon2 - z.lon) * kx - ax
        val dy = (lat2 - z.lat) * M_PER_DEG - ay
        val a = dx * dx + dy * dy
        if (a == 0.0) return 0.0
        val b = 2 * (ax * dx + ay * dy)
        val c = ax * ax + ay * ay - z.radiusM * z.radiusM
        val disc = b * b - 4 * a * c
        if (disc <= 0) return 0.0
        val s = sqrt(disc)
        val t1 = max(0.0, (-b - s) / (2 * a))
        val t2 = min(1.0, (-b + s) / (2 * a))
        return if (t2 > t1) (t2 - t1) * sqrt(a) else 0.0
    }

    private const val M_PER_DEG = 111_320.0
    private const val M_PER_KM = 1000.0

    /** Under this, a route only grazes the edge of the zone (a few points of the road on the circle). */
    private const val MIN_REPORTED_M = 50.0
}
