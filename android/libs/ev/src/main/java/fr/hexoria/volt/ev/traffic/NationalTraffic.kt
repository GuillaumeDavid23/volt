package fr.hexoria.volt.ev.traffic

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * The national traffic file published by the VoltNav relay (`tools/volt/traffic/relay`, format volt-traffic-1),
 * read the same way on Android and iOS. The platform downloads and gunzips it; this code only reads text, so it
 * needs no XML, calendar or HTTP class. The app sends nothing to get it: no position, destination or identifier.
 */
data class RoadEvent(
    val id: String,
    val version: Long,
    val source: String,
    val producer: String,
    val category: String,
    val kind: String,
    /** A confirmed road or carriageway closure: the only kind routing may one day treat as blocking. */
    val closed: Boolean,
    val certainty: Certainty,
    val status: Status,
    val startS: Long?,
    val endS: Long?,
    val severity: String,
    val road: String,
    val direction: String,
    val lanesRestricted: Int?,
    val points: List<GeoPoint>,
    val observedS: Long?,
    val location: String,
) {
    enum class Certainty { CERTAIN, PROBABLE, RISK, UNKNOWN }

    enum class Status { ACTIVE, PLANNED, SUSPENDED }
}

data class NationalTrafficFile(val producedS: Long, val events: List<RoadEvent>) {
    companion object {
        const val FORMAT = "volt-traffic-1"
        val COLUMNS = listOf(
            "id", "version", "source", "producer", "category", "kind", "closed", "certainty", "status", "start_s",
            "end_s", "severity", "road", "direction", "lanes_restricted", "points", "observed_s", "location",
        )

        /** Throws [IllegalArgumentException] on another format or a malformed header; skips a malformed line. */
        fun parse(text: String): NationalTrafficFile {
            val lines = text.lineSequence().iterator()
            require(lines.hasNext()) { "empty traffic file" }
            val head = lines.next().split('\t')
            require(head.first() == "#$FORMAT") { "not $FORMAT: ${head.first().take(40)}" }
            val produced = head.drop(1).firstOrNull { it.startsWith("produced_s=") }
                ?.substringAfter('=')?.toLongOrNull()
            requireNotNull(produced) { "no produced_s" }
            require(lines.hasNext() && lines.next().split('\t') == COLUMNS) { "unexpected columns" }
            val events = ArrayList<RoadEvent>()
            for (line in lines) {
                if (line.isNotEmpty()) event(line.split('\t'))?.let(events::add)
            }
            return NationalTrafficFile(produced, events)
        }

        private fun point(text: String): GeoPoint? {
            val ll = text.split(',')
            if (ll.size != 2) return null
            val lat = ll[0].toDoubleOrNull() ?: return null
            val lon = ll[1].toDoubleOrNull() ?: return null
            return if (lat in -90.0..90.0 && lon in -180.0..180.0) GeoPoint(lat, lon) else null
        }

        private fun certainty(text: String) = when (text) {
            "certain" -> RoadEvent.Certainty.CERTAIN
            "probable" -> RoadEvent.Certainty.PROBABLE
            "risk" -> RoadEvent.Certainty.RISK
            else -> RoadEvent.Certainty.UNKNOWN
        }

        private fun status(text: String) = when (text) {
            "planned" -> RoadEvent.Status.PLANNED
            "suspended" -> RoadEvent.Status.SUSPENDED
            else -> RoadEvent.Status.ACTIVE
        }

        private fun event(f: List<String>): RoadEvent? {
            if (f.size != COLUMNS.size) return null
            val points = f[15].split('|').mapNotNull(::point)
            if (points.isEmpty()) return null
            return RoadEvent(
                id = f[0],
                version = f[1].toLongOrNull() ?: 0,
                source = f[2],
                producer = f[3],
                category = f[4],
                kind = f[5],
                closed = f[6] == "1",
                certainty = certainty(f[7]),
                status = status(f[8]),
                startS = f[9].toLongOrNull(),
                endS = f[10].toLongOrNull(),
                severity = f[11],
                road = f[12],
                direction = f[13],
                lanesRestricted = f[14].toIntOrNull(),
                points = points,
                observedS = f[16].toLongOrNull(),
                location = f[17],
            )
        }
    }
}

/** How an event may be shown. Never present an unconfirmed or stale event as certain. */
enum class RoadEventShown { CONFIRMED, UNCONFIRMED, PLANNED, STALE, HIDDEN }

object RoadEventRules {
    /**
     * [validUntilS] comes from the index of the file: past it, nothing newer reached the phone, so every event is
     * stale whatever it says. An event whose start is now passed is no longer planned.
     */
    fun shown(event: RoadEvent, nowS: Long, validUntilS: Long): RoadEventShown = when {
        event.endS != null && event.endS <= nowS -> RoadEventShown.HIDDEN
        event.status == RoadEvent.Status.SUSPENDED -> RoadEventShown.HIDDEN
        nowS > validUntilS -> RoadEventShown.STALE
        event.startS != null && event.startS > nowS -> RoadEventShown.PLANNED
        event.certainty == RoadEvent.Certainty.CERTAIN -> RoadEventShown.CONFIRMED
        else -> RoadEventShown.UNCONFIRMED
    }

    private val PADDED_ROAD = Regex("^([A-Z]+)0*(\\d+)$")

    /** The road as on its signs: "A0016" -> "A16", "N0020" -> "N20". */
    fun roadName(ref: String): String = PADDED_ROAD.find(ref)?.let { it.groupValues[1] + it.groupValues[2] } ?: ref

    /** Text the screens must show next to traffic information (Action B/C licences). */
    fun attribution(event: RoadEvent, observedText: String): String =
        "Information fournie par ${event.producer.ifEmpty { "Bison Futé" }} · $observedText"
}

/**
 * An event near the route, at [routeM] metres from the start. [sameWay] compares the event's compass direction
 * (TPEG northBound, eastBound…) with the route's heading there: true when they agree within 60° or the event
 * concerns both ways, false when they are opposite, null when the file gives no usable direction (ALERT-C
 * positive/negative needs the location table) or the angle is in between. [lengthM]: how much of the route lies between
 * its points, null for an event reported at a single place.
 */
data class RoadEventOnRoute(
    val event: RoadEvent,
    val routeM: Double,
    val offRouteM: Double,
    val sameWay: Boolean? = null,
    val lengthM: Double? = null,
)

/**
 * Projects events on a route polyline. An event is kept when one of its points lies within [corridorM] of the
 * route; a closure only when all its points do, so a closed road crossing the route is not taken for the route.
 * Which carriageway an event is on is not known from the file: the graph matching of the routing thread decides.
 */
class RoadEventsAlongRoute(private val route: List<GeoPoint>, private val corridorM: Double = DEFAULT_CORRIDOR_M) {
    private val cumulative = DoubleArray(route.size).also { c ->
        for (i in 1 until route.size) c[i] = c[i - 1] + metres(route[i - 1], route[i])
    }

    fun find(events: List<RoadEvent>): List<RoadEventOnRoute> {
        if (route.size < 2) return emptyList()
        return events.mapNotNull { e ->
            val hits = e.points.map(::project)
            val near = hits.filter { it.off <= corridorM }
            when {
                near.isEmpty() -> null

                e.closed && near.size < hits.size -> null

                else -> near.minBy { it.along }.let { first ->
                    val length = (near.maxOf { it.along } - first.along).takeIf { it > 0 }
                    RoadEventOnRoute(e, first.along, first.off, sameWay(e, first.headingDeg), length)
                }
            }
        }.sortedBy { it.routeM }
    }

    private data class Hit(val along: Double, val off: Double, val headingDeg: Double)

    /** Nearest point of the polyline: distance along it, distance off it, heading of its segment (0 = north). */
    private fun project(p: GeoPoint): Hit {
        var best = Double.MAX_VALUE
        var along = 0.0
        var heading = 0.0
        val kx = M_PER_DEG * cos(p.lat * PI / 180)
        for (i in 1 until route.size) {
            val a = route[i - 1]
            val b = route[i]
            val ax = (a.lon - p.lon) * kx
            val ay = (a.lat - p.lat) * M_PER_DEG
            val dx = (b.lon - a.lon) * kx
            val dy = (b.lat - a.lat) * M_PER_DEG
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val x = ax + t * dx
            val y = ay + t * dy
            val d = sqrt(x * x + y * y)
            if (d < best) {
                best = d
                along = cumulative[i - 1] + t * sqrt(len2)
                heading = (atan2(dx, dy) * 180 / PI + FULL_TURN) % FULL_TURN
            }
        }
        return Hit(along, best, heading)
    }

    private fun sameWay(event: RoadEvent, headingDeg: Double): Boolean? {
        if (event.direction == "bothWays") return true
        val compass = COMPASS[event.direction] ?: return null
        val diff = abs(((headingDeg - compass) % FULL_TURN + FULL_TURN + HALF_TURN) % FULL_TURN - HALF_TURN)
        return when {
            diff <= AGREE_DEG -> true
            diff >= HALF_TURN - AGREE_DEG -> false
            else -> null
        }
    }

    private fun metres(a: GeoPoint, b: GeoPoint): Double {
        val kx = M_PER_DEG * cos((a.lat + b.lat) / 2 * PI / 180)
        val dx = (b.lon - a.lon) * kx
        val dy = (b.lat - a.lat) * M_PER_DEG
        return sqrt(dx * dx + dy * dy)
    }

    companion object {
        const val DEFAULT_CORRIDOR_M = 60.0
        private const val FULL_TURN = 360.0
        private const val HALF_TURN = 180.0
        private const val AGREE_DEG = 60.0
        private val COMPASS = mapOf(
            "northBound" to 0.0,
            "eastBound" to 90.0,
            "southBound" to 180.0,
            "westBound" to 270.0,
        )
        private const val M_PER_DEG = 111_320.0
    }
}
