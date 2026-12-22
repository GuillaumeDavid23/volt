package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.energy.headingDeg
import kotlin.math.abs

/**
 * What makes a route look natural or not, read from the map: length on small roads and turns back.
 *
 * @param minorKm null when the map did not say what too much of the route is.
 */
data class RouteShape(val minorKm: Double?, val uTurns: Int) {
    companion object {
        /** The router's flat arrays: [lat, lon, distM, timeS, altM] and [kind, inCity] per point. */
        private const val STRIDE = 5
        private const val ROAD_STRIDE = 2

        /** routing::volt::RoadKind (libs/routing/volt_route_profile.hpp). */
        private const val KIND_UNKNOWN = 0
        private val MINOR_KINDS = 6..7

        /** The links from the start and to the finish are not on a road: more than this is a missing map. */
        private const val MAX_UNKNOWN_KM = 1.0
        private const val M_PER_KM = 1000.0

        /** Sharper than any bend, hairpins aside: counting one of them only keeps the recommended route. */
        private const val U_TURN_DEG = 160.0
        private const val MIN_LEG_M = 5.0

        /** Null when the arrays do not describe the same points. */
        @JvmStatic
        fun of(profile: DoubleArray?, roads: IntArray?): RouteShape? {
            if (profile == null || roads == null) return null
            val points = profile.size / STRIDE
            if (points < 2 || roads.size != points * ROAD_STRIDE) return null
            var minorM = 0.0
            var unknownM = 0.0
            var uTurns = 0
            var heading: Double? = null
            for (i in 1 until points) {
                val at = i * STRIDE
                val before = at - STRIDE
                val meters = profile[at + 2] - profile[before + 2]
                // The kind of a point is the one of the stretch that ends there.
                val kind = roads[i * ROAD_STRIDE]
                if (kind in MINOR_KINDS) minorM += meters
                if (kind == KIND_UNKNOWN) unknownM += meters
                if (meters < MIN_LEG_M) continue
                val next = headingDeg(profile[before], profile[before + 1], profile[at], profile[at + 1])
                if (heading != null && turnDeg(heading, next) > U_TURN_DEG) uTurns++
                heading = next
            }
            return RouteShape((minorM / M_PER_KM).takeIf { unknownM <= MAX_UNKNOWN_KM * M_PER_KM }, uTurns)
        }

        private fun turnDeg(a: Double, b: Double): Double = abs((b - a + 540.0) % 360.0 - 180.0)
    }
}
