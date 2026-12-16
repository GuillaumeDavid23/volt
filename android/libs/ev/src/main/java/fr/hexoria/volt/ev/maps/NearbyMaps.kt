package fr.hexoria.volt.ev.maps

import fr.hexoria.volt.ev.Geo
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Radius offered by "maps around you"; 25 km by default (decision of 16/12/2026). */
enum class NearbyRadius(val km: Int) {
    KM_25(25),
    KM_50(50),
    KM_100(100),
    ;

    companion object {
        val DEFAULT = KM_25

        fun ofKm(km: Int): NearbyRadius = entries.firstOrNull { it.km == km } ?: DEFAULT
    }
}

data class GeoPoint(val lat: Double, val lon: Double)

data class RegionDistance(val id: String, val distanceKm: Double)

/**
 * Finds the map regions within a radius by sampling points and asking the map engine which region
 * holds each one. Sampling keeps the native side to a plain point lookup and the logic testable here.
 */
object NearbyRegions {
    /** Points per radius on the grid; at 25 km the step is 1 km, at 100 km it is 4 km. */
    private const val GRID_STEPS_PER_RADIUS = 25
    private const val RING_POINTS = 72
    private const val MAX_LAT = 85.0

    fun samplePoints(center: GeoPoint, radiusKm: Double): List<GeoPoint> {
        require(radiusKm > 0) { "radius must be positive" }
        val stepKm = radiusKm / GRID_STEPS_PER_RADIUS
        val kmPerDegLon = Geo.KM_PER_DEGREE_LAT * max(cos(Math.toRadians(center.lat)), 0.01)
        val points = ArrayList<GeoPoint>()
        points += center
        for (i in -GRID_STEPS_PER_RADIUS..GRID_STEPS_PER_RADIUS) {
            for (j in -GRID_STEPS_PER_RADIUS..GRID_STEPS_PER_RADIUS) {
                val dy = i * stepKm
                val dx = j * stepKm
                val inside = dx * dx + dy * dy <= radiusKm * radiusKm
                if (inside && (i != 0 || j != 0)) points += offset(center, dx, dy, kmPerDegLon)
            }
        }
        // The ring catches regions that only touch the edge of the circle between grid points.
        for (k in 0 until RING_POINTS) {
            val a = 2 * Math.PI * k / RING_POINTS
            points += offset(center, radiusKm * cos(a), radiusKm * sin(a), kmPerDegLon)
        }
        return points
    }

    /**
     * [ids] holds the region of each point of [points] ("" outside any region). Returns each region
     * once with its closest sampled distance, nearest first; the region under [center] comes first.
     */
    fun rank(center: GeoPoint, points: List<GeoPoint>, ids: List<String>): List<RegionDistance> {
        require(points.size == ids.size) { "one id per point" }
        val best = LinkedHashMap<String, Double>()
        for (k in points.indices) {
            val id = ids[k]
            if (id.isEmpty()) continue
            val d = Geo.distanceKm(center.lat, center.lon, points[k].lat, points[k].lon)
            val prev = best[id]
            if (prev == null || d < prev) best[id] = d
        }
        return best.map { RegionDistance(it.key, (it.value * 10).roundToInt() / 10.0) }
            .sortedWith(compareBy({ it.distanceKm }, { it.id }))
    }

    private fun offset(c: GeoPoint, dxKm: Double, dyKm: Double, kmPerDegLon: Double): GeoPoint {
        val lat = (c.lat + dyKm / Geo.KM_PER_DEGREE_LAT).coerceIn(-MAX_LAT, MAX_LAT)
        var lon = c.lon + dxKm / kmPerDegLon
        if (lon > 180) lon -= 360
        if (lon < -180) lon += 360
        return GeoPoint(lat, min(max(lon, -180.0), 180.0))
    }
}
