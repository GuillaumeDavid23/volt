package fr.hexoria.volt.ev.radar

/**
 * A fixed speed camera on the current route, as the routing core knows it (OpenStreetMap data in the
 * offline maps). Its position is only used to build [DangerZone]s; it is never shown nor spoken.
 *
 * @param distanceM distance from the route start.
 * @param lat latitude, used only to make the zone offset stable from one trip to the next.
 * @param roadLimitKmh speed limit of the road there, null when unknown.
 */
data class RouteCamera(
    val distanceM: Double,
    val lat: Double,
    val lon: Double,
    val motorway: Boolean,
    val roadLimitKmh: Int?,
)

/** A stretch of the route announced as a "zone de danger", from [startM] to [endM] along the route. */
data class DangerZone(val startM: Double, val endM: Double) {
    val lengthM: Double get() = endM - startM

    fun contains(distanceM: Double): Boolean = distanceM in startM..endM
}

/**
 * Builds French "zones de danger" from the cameras of a route, without revealing where the cameras are.
 *
 * - Fixed length by road, as used by the driving-assistance industry since the 2011-2012 agreement with the
 *   French State: 500 m in town (limit ≤ 50 km/h), 4 km on motorways, 2 km elsewhere.
 * - The camera is not in the middle of its zone: the zone starts a fraction of its length before it, a fraction
 *   between 25 % and 75 % drawn from the camera's own coordinates. The same camera always gives the same zone,
 *   so driving the same road many times reveals nothing more.
 * - Zones that overlap or nearly touch are merged into one, so a cluster of cameras cannot be counted.
 */
object DangerZonePlanner {
    const val URBAN_LENGTH_M = 500.0
    const val ROAD_LENGTH_M = 2_000.0
    const val MOTORWAY_LENGTH_M = 4_000.0
    private const val URBAN_LIMIT_KMH = 50

    /** Zones closer than this are merged: a 30 s gap at 30 km/h is not worth a second announcement. */
    const val MERGE_GAP_M = 250.0
    private const val MIN_FRACTION = 0.25
    private const val FRACTION_SPAN = 0.5
    private const val COORD_SCALE = 10_000.0

    fun lengthFor(camera: RouteCamera): Double = when {
        camera.motorway -> MOTORWAY_LENGTH_M
        camera.roadLimitKmh != null && camera.roadLimitKmh <= URBAN_LIMIT_KMH -> URBAN_LENGTH_M
        else -> ROAD_LENGTH_M
    }

    fun plan(cameras: List<RouteCamera>): List<DangerZone> {
        val raw = cameras.map { camera ->
            val length = lengthFor(camera)
            val start = (camera.distanceM - length * offsetFraction(camera)).coerceAtLeast(0.0)
            DangerZone(start, start + length)
        }.sortedBy { it.startM }
        val merged = ArrayList<DangerZone>()
        for (zone in raw) {
            val last = merged.lastOrNull()
            if (last != null && zone.startM <= last.endM + MERGE_GAP_M) {
                merged[merged.size - 1] = DangerZone(last.startM, maxOf(last.endM, zone.endM))
            } else {
                merged += zone
            }
        }
        return merged
    }

    /** Stable pseudo-random fraction in [0.25, 0.75), from the camera's coordinates rounded to about 10 m. */
    fun offsetFraction(camera: RouteCamera): Double {
        val key = Math.round(camera.lat * COORD_SCALE) * 31 + Math.round(camera.lon * COORD_SCALE)
        val unit = (mix(key) ushr 11).toDouble() / (1L shl 53).toDouble()
        return MIN_FRACTION + FRACTION_SPAN * unit
    }

    // SplitMix64 finaliser: spreads close coordinates over the whole range.
    @Suppress("MagicNumber")
    private fun mix(value: Long): Long {
        var z = value + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
