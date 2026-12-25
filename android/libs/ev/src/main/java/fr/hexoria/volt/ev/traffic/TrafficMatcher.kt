package fr.hexoria.volt.ev.traffic

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Directed road segment of the offline graph, identical to the C++ `traffic::TrafficInfo::RoadSegmentId`
 * plus the map it belongs to. Feature ids are only unique inside one mwm and change when the map is
 * updated, so the mwm name and data version are part of the key: after a map update, old traffic simply
 * no longer matches any edge (agreed with the Routing Engine 2.0 thread, 16/12/2026).
 */
data class EdgeKey(
    val mwmName: String,
    val mwmVersion: Long,
    val featureId: Int,
    val segmentIdx: Int,
    val forward: Boolean,
)

/**
 * An edge near a point. [refs] are all the road numbers of the way, normalised (`A 16;E 402` gives
 * `A16` and `E402`); empty when the way has none. [isLink] marks slip roads and interchange ramps.
 */
data class EdgeCandidate(
    val key: EdgeKey,
    val refs: Set<String>,
    val bearingDeg: Double,
    val distanceM: Double,
    val isLink: Boolean = false,
)

/** One edge of a path, with what the matcher needs to check the intermediate edges. */
data class PathEdge(val key: EdgeKey, val refs: Set<String>, val lengthM: Double, val isLink: Boolean = false)

/**
 * What the traffic engine needs from the offline road graph. Implemented by the routing side over the
 * C++ engine (JNI, Routing Engine 2.0 plan step 3) and by a fake graph in tests. An edge travelled in
 * both directions is returned twice, once per [EdgeKey.forward] value.
 */
interface RoadGraphView {
    fun candidatesNear(point: GeoPoint, radiusM: Double): List<EdgeCandidate>

    /**
     * Best directed path from [from] to [to] (both included), or null if none shorter than [maxLengthM]. The
     * path is the shortest one where an edge that does not carry [preferredRef] (when not null) counts
     * [OFF_REF_COST_FACTOR] times its length: a closure of a motorway follows the motorway, not a shorter
     * parallel street.
     */
    fun pathBetween(from: EdgeKey, to: EdgeKey, maxLengthM: Double, preferredRef: String?): List<PathEdge>?

    companion object {
        const val OFF_REF_COST_FACTOR = 4.0
    }
}

enum class MatchConfidence { HIGH, MEDIUM, LOW }

enum class UnmatchedReason {
    /** No road of the graph near the event (map not downloaded, or event off the road network). */
    NO_ROAD_NEARBY,

    /** Roads are near, but none carries the event's road number: refusing to guess a parallel road. */
    ROAD_REF_MISMATCH,

    /** Both ends found, but no plausible directed path between them. */
    NO_PATH,
}

sealed interface MatchResult {
    data class Matched(val edges: Set<EdgeKey>, val confidence: MatchConfidence) : MatchResult

    data class Unmatched(val reason: UnmatchedReason) : MatchResult
}

/**
 * Places a [TrafficLocation] on the graph. Only a HIGH match can make a closure "confirmed".
 *
 * Linear events: the best directed path between the two anchors, chosen by a score combining length
 * versus straight distance, distance of the anchors to the event's points, heading of the first edge,
 * and the share of the path that carries the event's road number. A path that runs on a road with
 * another number (other than unnumbered links) is rejected. If a clearly different path scores
 * almost as well, the match is ambiguous and LOW.
 *
 * Point events never get HIGH: a point has no extent and its carriageway is rarely certain.
 *
 * Cost bound: at most [maxAnchors] candidates per end, so at most `maxAnchors²` path searches per
 * direction.
 */
class TrafficMatcher(
    private val graph: RoadGraphView,
    private val searchRadiusM: Double = 60.0,
    // Mountain roads wind: the N22 below Andorra runs 2.8 km for 1.4 km as the crow flies.
    private val maxDetourRatio: Double = 2.5,
    private val detourSlackM: Double = 500.0,
    private val maxAnchors: Int = 3,
) {
    fun match(location: TrafficLocation): MatchResult {
        val anchors = location.points.map { candidatesFor(it, location.roadRef) }
        anchors.filterIsInstance<Anchors.None>().firstOrNull()?.let { return MatchResult.Unmatched(it.reason) }
        val found = anchors.map { it as Anchors.Found }
        return if (location.isLinear) {
            matchLinear(location, found[0], found[1])
        } else {
            matchPoint(location, found[0])
        }
    }

    private fun matchPoint(location: TrafficLocation, anchors: Anchors.Found): MatchResult {
        val heading = location.headingDeg
        val oriented = if (heading == null || location.direction == EventDirection.BOTH) {
            anchors.candidates
        } else {
            anchors.candidates.filter { angleDiff(it.bearingDeg, heading) <= POINT_HEADING_TOLERANCE_DEG }
        }
        if (oriented.isEmpty()) return MatchResult.Unmatched(UnmatchedReason.NO_ROAD_NEARBY)
        val nearest = oriented.minBy { it.distanceM }
        // Everything about as close as the nearest edge: both carriageways, or a service road alongside.
        val close = oriented.filter { it.distanceM <= nearest.distanceM + POINT_AMBIGUITY_M }
        val roads = close.map { roadOf(it.key) }.toSet()
        val confidence = if (anchors.refConfirmed && roads.size == 1) MatchConfidence.MEDIUM else MatchConfidence.LOW
        return MatchResult.Matched(close.map { it.key }.toSet(), confidence)
    }

    private fun matchLinear(location: TrafficLocation, from: Anchors.Found, to: Anchors.Found): MatchResult {
        val (a, b) = location.points
        val forward = rankPaths(location, from, to, a, b)
        val needsReverse = location.direction != EventDirection.ALONG
        val reverse = if (needsReverse) rankPaths(location, to, from, b, a) else emptyList()
        val chosen = listOfNotNull(forward.firstOrNull(), reverse.firstOrNull())
        if (chosen.isEmpty()) return MatchResult.Unmatched(UnmatchedReason.NO_PATH)
        val ambiguous = isAmbiguous(forward) || isAmbiguous(reverse)
        val confidence = when {
            location.direction == EventDirection.UNKNOWN || ambiguous -> MatchConfidence.LOW
            needsReverse && chosen.size < 2 -> MatchConfidence.LOW
            from.refConfirmed && to.refConfirmed -> MatchConfidence.HIGH
            else -> MatchConfidence.MEDIUM
        }
        return MatchResult.Matched(chosen.flatMap { p -> p.edges.map { it.key } }.toSet(), confidence)
    }

    private data class ScoredPath(val edges: List<PathEdge>, val score: Double)

    private data class Leg(val start: EdgeCandidate, val end: EdgeCandidate, val straightM: Double, val bearing: Double)

    private fun rankPaths(
        location: TrafficLocation,
        starts: Anchors.Found,
        ends: Anchors.Found,
        from: GeoPoint,
        to: GeoPoint,
    ): List<ScoredPath> {
        val straight = distanceM(from, to)
        val budget = straight * maxDetourRatio + detourSlackM
        val bearing = bearingDeg(from, to)
        val pairs = starts.candidates.take(maxAnchors).flatMap { s -> ends.candidates.take(maxAnchors).map { s to it } }
        return pairs.mapNotNull { (s, e) ->
            graph.pathBetween(s.key, e.key, budget, location.roadRef)?.let { path ->
                score(path, location.roadRef, Leg(s, e, straight, bearing))?.let { ScoredPath(path, it) }
            }
        }.sortedBy { it.score }
    }

    /** Lower is better; null when the path leaves the event's road. */
    private fun score(path: List<PathEdge>, ref: String?, leg: Leg): Double? {
        val length = path.sumOf { it.lengthM }.coerceAtLeast(1.0)
        var refShare = 1.0
        if (ref != null) {
            val foreign = path.filter { it.refs.isNotEmpty() && ref !in it.refs && !it.isLink }.sumOf { it.lengthM }
            val own = path.filter { ref in it.refs }.sumOf { it.lengthM }
            refShare = own / length
            if (foreign > MAX_FOREIGN_SHARE * length || refShare < MIN_REF_SHARE) return null
        }
        val detour = abs(length - leg.straightM) / leg.straightM.coerceAtLeast(MIN_STRAIGHT_M)
        val anchorDistance = (leg.start.distanceM + leg.end.distanceM) / (2 * searchRadiusM)
        // Heading only matters for short events, where the first edge follows the event direction.
        val headingPenalty = if (leg.straightM <
            SHORT_EVENT_M
        ) {
            angleDiff(leg.start.bearingDeg, leg.bearing) / 180.0
        } else {
            0.0
        }
        return detour + anchorDistance + headingPenalty + (1.0 - refShare)
    }

    /** A second path on other edges scoring almost as well as the best one. */
    private fun isAmbiguous(paths: List<ScoredPath>): Boolean {
        val best = paths.firstOrNull() ?: return false
        val bestRoads = best.edges.map { roadOf(it.key) }.toSet()
        return paths.drop(1).any { other ->
            val roads = other.edges.map { roadOf(it.key) }.toSet()
            val shared = roads.intersect(bestRoads).size.toDouble() / maxOf(roads.size, bestRoads.size)
            shared < MAX_SHARED_FOR_DISTINCT && other.score - best.score < AMBIGUITY_MARGIN
        }
    }

    private sealed interface Anchors {
        data class Found(val candidates: List<EdgeCandidate>, val refConfirmed: Boolean) : Anchors

        data class None(val reason: UnmatchedReason) : Anchors
    }

    private fun candidatesFor(point: GeoPoint, roadRef: String?): Anchors {
        val near = graph.candidatesNear(point, searchRadiusM).sortedBy { it.distanceM }
        if (near.isEmpty()) return Anchors.None(UnmatchedReason.NO_ROAD_NEARBY)
        val graphKnowsRefs = near.any { it.refs.isNotEmpty() }
        if (roadRef == null || !graphKnowsRefs) return Anchors.Found(near, refConfirmed = false)
        // The road itself, not its slip roads, which share its number and often run nearer the event point
        // (N22 below Andorra): they made a second path that turned the match ambiguous. Slip roads only
        // anchor the event when the road is not in reach.
        val sameRef = near.filter { roadRef in it.refs }.let { refs -> refs.filter { !it.isLink }.ifEmpty { refs } }
        return if (sameRef.isEmpty()) {
            Anchors.None(UnmatchedReason.ROAD_REF_MISMATCH)
        } else {
            Anchors.Found(sameRef, refConfirmed = true)
        }
    }

    private fun roadOf(key: EdgeKey) = Triple(key.mwmName, key.featureId, key.segmentIdx)

    companion object {
        private const val EARTH_RADIUS_M = 6_371_008.8
        private const val POINT_HEADING_TOLERANCE_DEG = 60.0
        private const val POINT_AMBIGUITY_M = 15.0
        private const val MAX_FOREIGN_SHARE = 0.1
        private const val MIN_REF_SHARE = 0.6
        private const val MIN_STRAIGHT_M = 50.0
        private const val SHORT_EVENT_M = 500.0
        private const val AMBIGUITY_MARGIN = 0.15
        private const val MAX_SHARED_FOR_DISTINCT = 0.5

        /**
         * Splits and normalises the road numbers of a map road: an OSM `ref` tag (`A 16;E 402`) or the
         * map's road shields, which carry the route network first (`FR:A-road/A 13;e-road/E 05`).
         */
        fun normaliseRefs(osmRef: String?): Set<String> =
            osmRef?.split(';')?.mapNotNull { Datex2Parser.normaliseRoadRef(it.substringAfterLast('/')) }?.toSet()
                .orEmpty()

        fun distanceM(a: GeoPoint, b: GeoPoint): Double {
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLon = Math.toRadians(b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
            return EARTH_RADIUS_M * sqrt(dLat * dLat + dLon * dLon)
        }

        /** Initial bearing in degrees, 0 = north, clockwise. */
        fun bearingDeg(a: GeoPoint, b: GeoPoint): Double {
            val dLat = b.lat - a.lat
            val dLon = (b.lon - a.lon) * cos(Math.toRadians((a.lat + b.lat) / 2))
            return (Math.toDegrees(atan2(dLon, dLat)) + 360.0) % 360.0
        }

        /** Smallest angle between two bearings, 0..180. */
        fun angleDiff(a: Double, b: Double): Double = abs((a - b + 540.0) % 360.0 - 180.0)
    }
}
