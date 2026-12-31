package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.energy.headingDeg
import fr.hexoria.volt.ev.routing.RouteShape
import kotlin.math.abs

/**
 * What a route drives on, read from the map.
 *
 * @param minorKm residential streets, lanes, service roads: the ones a driver calls « small roads ».
 * @param countryKm tertiary roads: narrow, but made for going from one village to the next.
 * The « in a town » flag of the maps is left out: it follows the limits of the communes, and most of the N12 between
 * Brest and Rennes would be « in town ».
 *
 * @param turns changes of direction at a junction, bends left out.
 */
data class RoadFigures(
    val motorwayKm: Double,
    val mainKm: Double,
    val countryKm: Double,
    val minorKm: Double,
    val turns: Int,
    val uTurns: Int,
) {
    companion object {
        private const val STRIDE = 5
        private const val ROAD_STRIDE = 2
        private const val M_PER_KM = 1000.0
        private const val MOTORWAY = 1
        private const val TERTIARY = 5
        private val MAIN = 2..4
        private val MINOR = 6..7
        private const val TURN_DEG = 45.0
        private const val HALF_TURN = 180.0

        /** Shorter pieces have no direction worth comparing: roundabouts, slip roads. */
        private const val MIN_LEG_M = 25.0

        /**
         * From the router's flat arrays ([RouteShape.of]): [lat, lon, distM, timeS, altM] and [kind, inCity] a point.
         * Null when they do not describe the same points, or when the map leaves too much of the route unknown.
         */
        fun of(profile: DoubleArray?, kinds: IntArray?): RoadFigures? =
            fromShape(profile, kinds, RouteShape.of(profile, kinds))

        /** [shape] must come from these same two arrays. */
        fun fromShape(profile: DoubleArray?, kinds: IntArray?, shape: RouteShape?): RoadFigures? {
            if (profile == null || kinds == null || shape?.minorKm == null) return null
            if (kinds.size != profile.size / STRIDE * ROAD_STRIDE) return null
            val meters = DoubleArray(KINDS)
            for (i in 1 until profile.size / STRIDE) {
                val length = profile[i * STRIDE + 2] - profile[(i - 1) * STRIDE + 2]
                val kind = kinds[i * ROAD_STRIDE].coerceIn(0, KINDS - 1)
                meters[kind] += length
            }
            return RoadFigures(
                motorwayKm = meters[MOTORWAY] / M_PER_KM,
                mainKm = MAIN.sumOf { meters[it] } / M_PER_KM,
                countryKm = meters[TERTIARY] / M_PER_KM,
                minorKm = MINOR.sumOf { meters[it] } / M_PER_KM,
                turns = turns(profile, kinds),
                uTurns = shape.uTurns,
            )
        }

        private const val KINDS = 9

        /** A sharp change of direction where the road also changes of kind: a bend keeps its road. */
        private fun turns(profile: DoubleArray, kinds: IntArray): Int {
            var count = 0
            var heading: Double? = null
            var kind = 0
            for (i in 1 until profile.size / STRIDE) {
                val a = (i - 1) * STRIDE
                val b = i * STRIDE
                if (profile[b + 2] - profile[a + 2] < MIN_LEG_M) continue
                val next = headingDeg(profile[a], profile[a + 1], profile[b], profile[b + 1])
                val road = kinds[i * ROAD_STRIDE]
                val before = heading
                if (before != null && road != kind) {
                    val deg = abs((next - before + 540.0) % 360.0 - HALF_TURN)
                    if (deg > TURN_DEG) count++
                }
                heading = next
                kind = road
            }
            return count
        }
    }
}
