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

    override fun pathBetween(from: EdgeKey, to: EdgeKey, maxLengthM: Double): List<PathEdge>? {
        pathSearches++
        val byKey = edges.associateBy { it.key }
        val start = byKey[from] ?: return null
        val dist = HashMap<EdgeKey, Double>()
        val prev = HashMap<EdgeKey, EdgeKey>()
        val queue = PriorityQueue<Pair<Double, Edge>>(compareBy { it.first })
        dist[from] = length(start)
        queue += dist.getValue(from) to start
        while (queue.isNotEmpty()) {
            val (d, e) = queue.poll()
            if (d > maxLengthM) return null
            if (e.key == to) {
                return generateSequence(to) { prev[it] }.toList().reversed().map {
                    val edge = byKey.getValue(it)
                    PathEdge(it, edge.refs, length(edge), edge.isLink)
                }
            }
            if (d > dist.getValue(e.key)) continue
            for (n in edges) {
                // Connected end to start, no U-turn on the same segment.
                if (n.from != e.to ||
                    (n.key.featureId == e.key.featureId && n.key.segmentIdx == e.key.segmentIdx)
                ) {
                    continue
                }
                val nd = d + length(n)
                if (nd < (dist[n.key] ?: Double.MAX_VALUE)) {
                    dist[n.key] = nd
                    prev[n.key] = e.key
                    queue += nd to n
                }
            }
        }
        return null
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
