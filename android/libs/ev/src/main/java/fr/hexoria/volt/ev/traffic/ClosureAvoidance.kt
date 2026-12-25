package fr.hexoria.volt.ev.traffic

import java.util.PriorityQueue
import kotlin.math.roundToLong

/**
 * A car road of the offline maps, one line of `routing::volt::ForEachCarRoadLine` (C++):
 * `mwm<TAB>version<TAB>featureId<TAB>ref<TAB>oneway<TAB>link<TAB>lat,lon;lat,lon;...`. Segment `i` of the road runs
 * from point `i` to point `i + 1`, as in the routing graph.
 */
data class RoadPolyline(
    val mwmName: String,
    val mwmVersion: Long,
    val featureId: Int,
    val refs: Set<String>,
    val oneway: Boolean,
    val isLink: Boolean,
    val points: List<GeoPoint>,
) {
    companion object {
        private const val FIELDS = 7

        /** Null on a malformed line. */
        fun parse(line: String): RoadPolyline? {
            val f = line.split('\t')
            if (f.size != FIELDS) return null
            val points = f[6].split(';').mapNotNull { p ->
                val ll = p.split(',')
                val lat = ll.getOrNull(0)?.toDoubleOrNull()
                val lon = ll.getOrNull(1)?.toDoubleOrNull()
                if (ll.size == 2 && lat != null && lon != null) GeoPoint(lat, lon) else null
            }
            val version = f[1].toLongOrNull() ?: return null
            val id = f[2].toIntOrNull() ?: return null
            if (points.size < 2 || f[0].isEmpty()) return null
            return RoadPolyline(
                f[0],
                version,
                id,
                TrafficMatcher.normaliseRefs(
                    f[3].ifEmpty {
                        null
                    },
                ),
                f[4] == "1",
                f[5] == "1",
                points,
            )
        }
    }
}

/**
 * [RoadGraphView] over the roads around one event. Roads join where they share a point (rounded to about a metre),
 * as the map's road features do at junctions.
 */
class PolylineRoadGraph(roads: List<RoadPolyline>) : RoadGraphView {
    private class Edge(
        val key: EdgeKey,
        val from: GeoPoint,
        val to: GeoPoint,
        val refs: Set<String>,
        val link: Boolean,
    ) {
        val length = TrafficMatcher.distanceM(from, to)
        val bearing = TrafficMatcher.bearingDeg(from, to)
    }

    private val edges = roads.flatMap { r ->
        r.points.zipWithNext().flatMapIndexed { i, (a, b) ->
            val forward = Edge(EdgeKey(r.mwmName, r.mwmVersion, r.featureId, i, true), a, b, r.refs, r.isLink)
            if (r.oneway) {
                listOf(forward)
            } else {
                listOf(forward, Edge(EdgeKey(r.mwmName, r.mwmVersion, r.featureId, i, false), b, a, r.refs, r.isLink))
            }
        }
    }
    private val byKey = edges.associateBy { it.key }
    private val outgoing = edges.groupBy { node(it.from) }
    private val byEnds = edges.groupBy { node(it.from) to node(it.to) }

    /**
     * [keys] and the same pieces of road in a neighbouring map: a road crossing a map border is in both maps, and the
     * matched path may jump from one copy to the other where they overlap.
     */
    fun withTwins(keys: Set<EdgeKey>): Set<EdgeKey> = keys.flatMapTo(HashSet()) { k ->
        val e = byKey[k] ?: return@flatMapTo listOf(k)
        byEnds[node(e.from) to node(e.to)].orEmpty().map { it.key } + k
    }

    private fun node(p: GeoPoint) = (p.lat * NODE_ROUNDING).roundToLong() to (p.lon * NODE_ROUNDING).roundToLong()

    override fun candidatesNear(point: GeoPoint, radiusM: Double): List<EdgeCandidate> = edges.mapNotNull { e ->
        val d = distanceToSegmentM(point, e.from, e.to)
        if (d <= radiusM) EdgeCandidate(e.key, e.refs, e.bearing, d, e.link) else null
    }

    override fun pathBetween(from: EdgeKey, to: EdgeKey, maxLengthM: Double, preferredRef: String?): List<PathEdge>? {
        val start = byKey[from] ?: return null
        val search = Search(preferredRef, maxLengthM)
        search.reach(start, search.cost(start), start.length, null)
        while (search.queue.isNotEmpty()) {
            val (c, e) = search.queue.poll()
            if (c > search.best.getValue(e.key)) continue
            if (e.key == to) return trace(to, search.previous)
            val l = search.length.getValue(e.key)
            outgoing[node(e.to)].orEmpty().filterNot { it.key.sameSegment(e.key) }.forEach {
                search.reach(it, c + search.cost(it), l + it.length, e.key)
            }
        }
        return null
    }

    /** Dijkstra state on the biased cost of [RoadGraphView.pathBetween], cut on the real length. */
    private class Search(val preferredRef: String?, val maxLengthM: Double) {
        val best = HashMap<EdgeKey, Double>()
        val length = HashMap<EdgeKey, Double>()
        val previous = HashMap<EdgeKey, EdgeKey>()
        val queue = PriorityQueue<Pair<Double, Edge>>(compareBy { it.first })

        fun cost(e: Edge) = if (preferredRef == null ||
            preferredRef in e.refs
        ) {
            e.length
        } else {
            e.length * RoadGraphView.OFF_REF_COST_FACTOR
        }

        fun reach(e: Edge, cost: Double, lengthM: Double, from: EdgeKey?) {
            if (lengthM > maxLengthM || cost >= (best[e.key] ?: Double.MAX_VALUE)) return
            best[e.key] = cost
            length[e.key] = lengthM
            from?.let { previous[e.key] = it }
            queue += cost to e
        }
    }

    private fun trace(to: EdgeKey, previous: Map<EdgeKey, EdgeKey>) =
        generateSequence(to) { previous[it] }.toList().asReversed().map {
            val e = byKey.getValue(it)
            PathEdge(it, e.refs, e.length, e.link)
        }

    private fun EdgeKey.sameSegment(o: EdgeKey) =
        mwmName == o.mwmName && featureId == o.featureId && segmentIdx == o.segmentIdx

    companion object {
        private const val NODE_ROUNDING = 1e5

        fun distanceToSegmentM(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
            val kx = M_PER_DEG * kotlin.math.cos(Math.toRadians(p.lat))
            val ax = (a.lon - p.lon) * kx
            val ay = (a.lat - p.lat) * M_PER_DEG
            val dx = (b.lon - a.lon) * kx
            val dy = (b.lat - a.lat) * M_PER_DEG
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            return kotlin.math.hypot(ax + t * dx, ay + t * dy)
        }

        private const val M_PER_DEG = 111_320.0
    }
}

/** One closed directed segment, a line of `volt_closures.tsv` (see docs/volt/traffic/CLOSURES.md). */
data class ClosedSegment(val eventId: String, val road: String, val edge: EdgeKey)

/**
 * Which reported closures the router avoids (Guillaume, 25/12/2026, 6.1): only a closure of a stretch of road that is
 * certain, current and recent, placed on the map roads with a HIGH match. Everything else is only shown. The router
 * then rebuilds a route only when it runs on one of them (routing::volt::Closures, C++), so a route away from any
 * closure is unchanged, and a destination on a closed road stays reachable.
 */
object ClosureAvoidance {
    const val FORMAT = "#volt-closures-1"
    const val FILE_NAME = "volt_closures.tsv"
    private const val COLUMNS = "event_id\troad\tmwm\tversion\tfeature\tsegment\tforward"

    /** Roads up to this distance from a closure's two points are read to place it. */
    const val ROADS_MARGIN_M = 1500.0

    /** An event without end and without news for this long is left out (as [TrafficEvent.isOutdatedAt]). */
    const val MAX_SILENCE_S = 60L * 24 * 3600

    fun isCandidate(event: RoadEvent, nowS: Long, validUntilS: Long): Boolean = event.closed &&
        event.points.size == 2 &&
        RoadEventRules.shown(event, nowS, validUntilS) == RoadEventShown.CONFIRMED &&
        event.status == RoadEvent.Status.ACTIVE &&
        (event.startS == null || event.startS <= nowS) &&
        !(event.endS == null && nowS - (event.observedS ?: event.startS ?: 0) > MAX_SILENCE_S)

    /**
     * The event's place as the matcher reads it. The relay keeps the points in the order of the feed (from, then to):
     * a compass direction that contradicts it by more than 90° leaves the direction unknown, never guessed.
     */
    fun location(event: RoadEvent): TrafficLocation? {
        if (event.points.size !in 1..2) return null
        val ref = Datex2Parser.normaliseRoadRef(event.road)
        val heading = COMPASS[event.direction]
        val direction = when {
            event.direction == "bothWays" || event.direction == "allDirections" -> EventDirection.BOTH

            event.points.size == 2 && heading != null -> {
                val bearing = TrafficMatcher.bearingDeg(event.points[0], event.points[1])
                if (TrafficMatcher.angleDiff(bearing, heading) <=
                    RIGHT_ANGLE
                ) {
                    EventDirection.ALONG
                } else {
                    EventDirection.UNKNOWN
                }
            }

            else -> EventDirection.UNKNOWN
        }
        return TrafficLocation(event.points, ref, direction, heading.takeIf { event.points.size == 1 })
    }

    /** The closed segments of the [events] to avoid; [roadsAround] reads the map roads near the two points. */
    fun closedSegments(
        events: List<RoadEvent>,
        nowS: Long,
        validUntilS: Long,
        roadsAround: (GeoPoint, GeoPoint) -> List<RoadPolyline>,
    ): List<ClosedSegment> = events.filter { isCandidate(it, nowS, validUntilS) }.flatMap { e ->
        val location = location(e) ?: return@flatMap emptyList()
        val roads = roadsAround(e.points[0], e.points[1])
        val graph = PolylineRoadGraph(roads)
        val match = TrafficMatcher(graph).match(location)
        if (match is MatchResult.Matched && match.confidence == MatchConfidence.HIGH) {
            graph.withTwins(match.edges).sortedWith(compareBy({ it.mwmName }, { it.featureId }, { it.segmentIdx }))
                .map { ClosedSegment(e.id, RoadEventRules.roadName(e.road), it) }
        } else {
            emptyList()
        }
    }

    fun format(producedS: Long, validUntilS: Long, segments: List<ClosedSegment>): String = buildString {
        append(FORMAT).append("\tproduced_s=").append(producedS).append("\tvalid_until_s=").append(validUntilS)
        append('\n').append(COLUMNS).append('\n')
        for (s in segments) {
            val k = s.edge
            listOf(
                clean(s.eventId),
                clean(s.road),
                clean(k.mwmName),
                k.mwmVersion,
                k.featureId,
                k.segmentIdx,
                if (k.forward) 1 else 0,
            ).joinTo(this, "\t")
            append('\n')
        }
    }

    private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    private const val RIGHT_ANGLE = 90.0
    private val COMPASS = mapOf(
        "northBound" to 0.0,
        "northEastBound" to 45.0,
        "eastBound" to 90.0,
        "southEastBound" to 135.0,
        "southBound" to 180.0,
        "southWestBound" to 225.0,
        "westBound" to 270.0,
        "northWestBound" to 315.0,
    )
}
