package fr.hexoria.volt.ev.nav.junction

import kotlin.math.hypot

/** Side of the route's road at the fork. */
enum class ForkSide(val sign: Int) { LEFT(-1), RIGHT(1) }

/** Where a painted lane arrow points. The map has more ways: only their side matters here. */
enum class LaneWay { LEFT, THROUGH, RIGHT }

/** A lane before the fork, from the left. [taken] is the way of the route in this lane, null when it is not one. */
class JunctionLane(val ways: Set<LaneWay>, val taken: LaneWay?)

/**
 * A road of the junction, as the map gives it. [points] are x, y pairs in meters: origin at the fork, y ahead, x to the
 * right, in the driving direction. [lanes] is 0 when the map does not tell.
 */
class JunctionRoad(
    val points: FloatArray,
    val joins: Boolean = false,
    val isLink: Boolean = false,
    val lanes: Int = 0,
    val label: JunctionLabel = JunctionLabel(),
) {
    internal val startsAtFork: Boolean get() = points.size >= 2 && hypot(points[0], points[1]) < 1f
}

/** What the signs of a road say in the map. Raw values: see [RoadShield] and [destinations]. */
class JunctionLabel(
    val exit: String = "",
    val ref: String = "",
    val destinationRef: String = "",
    val destination: String = "",
) {
    /** At most [max] places, in the order of the map. */
    fun destinations(max: Int): List<String> =
        destination.split(';').map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max)

    /** Shields of the road it leads to, else of the road itself. No European numbers: signs give one. */
    fun shields(max: Int): List<RoadShield> {
        val target = RoadShield.parseAll(destinationRef)
        return target.ifEmpty { RoadShield.parseAll(ref) }.take(max)
    }

    val isEmpty: Boolean get() = exit.isEmpty() && destination.isBlank() && shields(1).isEmpty()
}

/**
 * The roads around the next fork of the route. [forkIndex] is the point of [route] that is the fork.
 * [lanesBefore] counts the lanes just before it, 0 when the map does not tell. The road has these lanes from
 * [lanesSince] meters before the fork only: a lane often opens just before an exit.
 */
@Suppress("LongParameterList")
class JunctionData(
    val side: ForkSide,
    val route: JunctionRoad,
    val forkIndex: Int,
    val others: List<JunctionRoad>,
    val lanes: List<JunctionLane>,
    val lanesBefore: Int = 0,
    val lanesSince: Float = 0f,
)

/** A road number, with the class that gives its color on French signs. */
data class RoadShield(val text: String, val kind: Kind) {
    enum class Kind { MOTORWAY, NATIONAL, DEPARTMENTAL, METROPOLITAN, OTHER }

    companion object {
        /** The map writes "FR:A-road/A 22;e-road/E 17". */
        fun parseAll(refs: String): List<RoadShield> = refs.split(';')
            .filterNot { it.startsWith("e-road/") }
            .map { it.substringAfterLast('/').trim() }
            .filter { it.isNotEmpty() && !EUROPEAN.matches(it) }
            .map { RoadShield(it, kindOf(it)) }
            .distinctBy { it.text.replace(" ", "") }

        private fun kindOf(text: String): Kind {
            if (text.length < 2 || !(text[1] == ' ' || text[1].isDigit())) return Kind.OTHER
            return when (text[0]) {
                'A' -> Kind.MOTORWAY
                'N' -> Kind.NATIONAL
                'D' -> Kind.DEPARTMENTAL
                'M' -> Kind.METROPOLITAN
                else -> Kind.OTHER
            }
        }

        private val EUROPEAN = Regex("E ?\\d+")
    }
}
