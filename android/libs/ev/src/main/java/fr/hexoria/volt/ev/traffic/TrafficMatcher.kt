package fr.hexoria.volt.ev.traffic

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Directed road segment of the offline graph, identical to the C++ `traffic::TrafficInfo::RoadSegmentId`
 * plus the map it belongs to: feature ids are only unique inside one mwm, so the mwm name and data
 * version are part of the key (agreed with the Routing Engine 2.0 thread on 16/12/2026).
 */
data class EdgeKey(
    val mwmName: String,
    val mwmVersion: Long,
    val featureId: Int,
    val segmentIdx: Int,
    val forward: Boolean,
)

/** An edge near a point, as returned by the routing graph. [roadRef] is normalised (`A16`, `N25`). */
data class EdgeCandidate(val key: EdgeKey, val roadRef: String?, val bearingDeg: Double, val distanceM: Double)

/**
 * What the traffic engine needs from the offline road graph. Implemented on the app side over the C++
 * engine (JNI) and by a fake graph in tests. Every edge travelled in both directions is returned twice,
 * once per [EdgeKey.forward] value, so direction is explicit.
 */
interface RoadGraphView {
    fun candidatesNear(point: GeoPoint, radiusM: Double): List<EdgeCandidate>

    /** Shortest directed path from [from] to [to] (both included), or null if none shorter than [maxLengthM]. */
    fun pathBetween(from: EdgeKey, to: EdgeKey, maxLengthM: Double): List<EdgeKey>?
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
 * Places a [TrafficLocation] on the graph.
 *
 * Rules, all chosen to avoid the classic failure of attaching an event to the wrong, parallel road:
 * - when the location has a road number and the graph knows road numbers, only candidates with the
 *   same number are used; if none matches the event stays unmatched;
 * - a linear location is the directed path between its two anchors; on a dual carriageway the
 *   opposite carriageway has no short path from `from` to `to`, which gives the direction;
 * - [EventDirection.BOTH] matches both orders; [EventDirection.UNKNOWN] does too, with LOW confidence;
 * - the path may be at most [maxDetourRatio] times the straight distance plus [detourSlackM].
 */
class TrafficMatcher(
    private val graph: RoadGraphView,
    private val searchRadiusM: Double = 60.0,
    private val maxDetourRatio: Double = 1.5,
    private val detourSlackM: Double = 500.0,
) {
    fun match(location: TrafficLocation): MatchResult {
        val anchors = location.points.map { candidatesFor(it, location.roadRef) }
        anchors.firstOrNull { it is Anchors.None }?.let { return MatchResult.Unmatched((it as Anchors.None).reason) }
        val lists = anchors.map { (it as Anchors.Found).candidates }
        val refConfirmed = anchors.all { (it as Anchors.Found).refConfirmed }
        return if (location.isLinear) {
            matchLinear(location, lists[0], lists[1], refConfirmed)
        } else {
            matchPoint(location, lists[0], refConfirmed)
        }
    }

    private fun matchPoint(
        location: TrafficLocation,
        candidates: List<EdgeCandidate>,
        refConfirmed: Boolean,
    ): MatchResult {
        // The closest road (both directions of it): a point event has no reliable heading in the feed.
        val nearest = candidates.minBy { it.distanceM }
        val sameRoad = candidates.filter { sameFeature(it.key, nearest.key) }.map { it.key }.toSet()
        val confidence = when {
            location.direction == EventDirection.UNKNOWN -> MatchConfidence.LOW
            refConfirmed -> MatchConfidence.HIGH
            else -> MatchConfidence.MEDIUM
        }
        return MatchResult.Matched(sameRoad, confidence)
    }

    private fun matchLinear(
        location: TrafficLocation,
        fromCandidates: List<EdgeCandidate>,
        toCandidates: List<EdgeCandidate>,
        refConfirmed: Boolean,
    ): MatchResult {
        val (from, to) = location.points
        val straightM = distanceM(from, to)
        val budget = straightM * maxDetourRatio + detourSlackM
        val forward = bestPath(fromCandidates, toCandidates, budget)
        val needsReverse = location.direction != EventDirection.ALONG
        val reverse = if (needsReverse) bestPath(toCandidates, fromCandidates, budget) else null
        val edges = (forward.orEmpty() + reverse.orEmpty()).toSet()
        if (edges.isEmpty()) return MatchResult.Unmatched(UnmatchedReason.NO_PATH)
        val confidence = when {
            location.direction == EventDirection.UNKNOWN -> MatchConfidence.LOW
            needsReverse && (forward == null || reverse == null) -> MatchConfidence.LOW
            refConfirmed -> MatchConfidence.HIGH
            else -> MatchConfidence.MEDIUM
        }
        return MatchResult.Matched(edges, confidence)
    }

    private fun bestPath(starts: List<EdgeCandidate>, ends: List<EdgeCandidate>, budgetM: Double): List<EdgeKey>? {
        var best: List<EdgeKey>? = null
        for (s in starts.sortedBy { it.distanceM }) {
            for (e in ends.sortedBy { it.distanceM }) {
                val path = graph.pathBetween(s.key, e.key, budgetM) ?: continue
                if (best == null || path.size < best.size) best = path
            }
        }
        return best
    }

    private sealed interface Anchors {
        data class Found(val candidates: List<EdgeCandidate>, val refConfirmed: Boolean) : Anchors

        data class None(val reason: UnmatchedReason) : Anchors
    }

    private fun candidatesFor(point: GeoPoint, roadRef: String?): Anchors {
        val near = graph.candidatesNear(point, searchRadiusM)
        if (near.isEmpty()) return Anchors.None(UnmatchedReason.NO_ROAD_NEARBY)
        if (roadRef == null) return Anchors.Found(near, refConfirmed = false)
        val graphKnowsRefs = near.any { it.roadRef != null }
        if (!graphKnowsRefs) return Anchors.Found(near, refConfirmed = false)
        val sameRef = near.filter { it.roadRef == roadRef }
        return if (sameRef.isEmpty()) {
            Anchors.None(UnmatchedReason.ROAD_REF_MISMATCH)
        } else {
            Anchors.Found(sameRef, refConfirmed = true)
        }
    }

    private fun sameFeature(a: EdgeKey, b: EdgeKey) =
        a.mwmName == b.mwmName && a.featureId == b.featureId && a.segmentIdx == b.segmentIdx

    companion object {
        private const val EARTH_RADIUS_M = 6_371_008.8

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
    }
}
