package fr.hexoria.volt.ev.traffic

import java.util.PriorityQueue
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tiny directed road graph for tests: nodes are points, edges join two nodes in one direction. */
class FakeRoadGraph : RoadGraphView {
    private data class Edge(
        val key: EdgeKey,
        val from: GeoPoint,
        val to: GeoPoint,
        val refs: Set<String>,
        val isLink: Boolean,
    )

    private val edges = ArrayList<Edge>()
    private var nextFeature = 1

    /** Number of path searches, to check the matcher bounds its work. */
    var pathSearches = 0
        private set

    /** Adds a road through [points]; one-way roads get only forward edges. [osmRef] is an OSM `ref` tag. */
    fun road(osmRef: String?, oneWay: Boolean, vararg points: GeoPoint, isLink: Boolean = false): Int {
        val feature = nextFeature++
        val refs = TrafficMatcher.normaliseRefs(osmRef)
        for (i in 0 until points.size - 1) {
            edges += Edge(EdgeKey(MWM, 1, feature, i, true), points[i], points[i + 1], refs, isLink)
            if (!oneWay) edges += Edge(EdgeKey(MWM, 1, feature, i, false), points[i + 1], points[i], refs, isLink)
        }
        return feature
    }

    fun keys(feature: Int, forward: Boolean) =
        edges.filter { it.key.featureId == feature && it.key.forward == forward }.map { it.key }.toSet()

    override fun candidatesNear(point: GeoPoint, radiusM: Double): List<EdgeCandidate> = edges.mapNotNull { e ->
        val d = distanceToSegmentM(point, e.from, e.to)
        if (d <= radiusM) EdgeCandidate(e.key, e.refs, TrafficMatcher.bearingDeg(e.from, e.to), d, e.isLink) else null
    }

    override fun pathBetween(from: EdgeKey, to: EdgeKey, maxLengthM: Double, preferredRef: String?): List<PathEdge>? {
        pathSearches++
        val byKey = edges.associateBy { it.key }
        val start = byKey[from] ?: return null
        // Search on the biased cost, cut on the real length.
        val best = HashMap<EdgeKey, Double>()
        val lengthTo = HashMap<EdgeKey, Double>()
        val prev = HashMap<EdgeKey, EdgeKey>()
        val queue = PriorityQueue<Pair<Double, Edge>>(compareBy { it.first })
        best[from] = cost(start, preferredRef)
        lengthTo[from] = length(start)
        queue += best.getValue(from) to start
        while (queue.isNotEmpty()) {
            val (c, e) = queue.poll()
            if (c > best.getValue(e.key)) continue
            if (e.key == to) {
                return generateSequence(to) { prev[it] }.toList().reversed().map {
                    val edge = byKey.getValue(it)
                    PathEdge(it, edge.refs, length(edge), edge.isLink)
                }
            }
            for (n in edges) {
                if (!follows(e, n)) continue
                val nl = lengthTo.getValue(e.key) + length(n)
                val nc = c + cost(n, preferredRef)
                if (nl <= maxLengthM && nc < (best[n.key] ?: Double.MAX_VALUE)) {
                    best[n.key] = nc
                    lengthTo[n.key] = nl
                    prev[n.key] = e.key
                    queue += nc to n
                }
            }
        }
        return null
    }

    /** Connected end to start, no U-turn on the same segment. */
    private fun follows(e: Edge, n: Edge) =
        n.from == e.to && !(n.key.featureId == e.key.featureId && n.key.segmentIdx == e.key.segmentIdx)

    private fun cost(e: Edge, preferredRef: String?): Double {
        val offRef = preferredRef != null && preferredRef !in e.refs
        return if (offRef) length(e) * RoadGraphView.OFF_REF_COST_FACTOR else length(e)
    }

    private fun length(e: Edge) = TrafficMatcher.distanceM(e.from, e.to)

    companion object {
        const val MWM = "France_Hauts-de-France_Pas-de-Calais"

        /** Point [eastM] metres east and [northM] metres north of a reference near Calais. */
        fun at(eastM: Double, northM: Double): GeoPoint {
            val lat0 = 50.93
            return GeoPoint(lat0 + northM / 111_195.0, 1.98 + eastM / (111_195.0 * cos(Math.toRadians(lat0))))
        }

        fun distanceToSegmentM(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
            val k = 111_195.0
            val c = cos(Math.toRadians(p.lat))
            val ax = (a.lon - p.lon) * k * c
            val ay = (a.lat - p.lat) * k
            val bx = (b.lon - p.lon) * k * c
            val by = (b.lat - p.lat) * k
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else max(0.0, min(1.0, -(ax * dx + ay * dy) / len2))
            val x = ax + t * dx
            val y = ay + t * dy
            return sqrt(x * x + y * y)
        }
    }
}
