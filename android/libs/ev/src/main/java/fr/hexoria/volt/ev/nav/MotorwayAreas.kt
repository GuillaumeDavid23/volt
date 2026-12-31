package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationAccess
import kotlin.math.abs
import kotlin.math.cos

/** What a driver finds in a motorway area, in the order it is told. */
enum class AreaOffer { CHARGE, FOOD, FUEL, TOILETS }

/**
 * A rest area, or a service area ([services]), [routeM] metres from the start of the route. An offer missing from
 * [offers] is not known to be absent: the map may not have it.
 */
data class MotorwayArea(
    val lat: Double,
    val lon: Double,
    val routeM: Double,
    val radiusM: Double,
    val services: Boolean,
    val offers: Set<AreaOffer>,
    /** Empty when the map has none. */
    val name: String,
) {
    /** The same place on any route: a route built again must not have it announced twice. */
    val id: String get() = "${(lat * ID_PER_DEG).toLong()}:${(lon * ID_PER_DEG).toLong()}"

    /** What stands within this distance of the centre is there. */
    val reachM: Double get() = radiusM.coerceIn(POINT_REACH_M, MAX_REACH_M)

    private companion object {
        const val ID_PER_DEG = 1_000
        const val POINT_REACH_M = 200.0
        const val MAX_REACH_M = 500.0
    }
}

/** From what the map has near the route to the areas a car on it can stop at. */
object MotorwayAreas {
    private const val FIELDS = 7
    private const val FOOD_BIT = 1
    private const val FUEL_BIT = 2
    private const val TOILETS_BIT = 4
    private const val ACCESS_FIELDS = 3
    private const val EARTH_M_PER_DEG = 111_195.0
    private const val M_PER_KM = 1000.0

    /**
     * Measured on real maps (docs/volt/MOTORWAY_AREAS.md): up to 270 s for an area of this carriageway, the longest
     * behind an interchange, and from 310 s for one across the motorway.
     */
    const val MAX_DETOUR_S = 290.0

    /** One place drawn twice (a point and its outline, the filling station and the restaurants) is said once. */
    const val SAME_PLACE_M = 700.0

    /** Lines of volt::ToLine (libs/map/volt_motorway_areas.hpp) found along a stretch starting at [fromM]. */
    fun parse(lines: Iterable<String>, fromM: Double): List<MotorwayArea> = lines.mapNotNull { line ->
        val f = line.split(';', limit = FIELDS)
        if (f.size < FIELDS) return@mapNotNull null
        val numbers = f.take(FIELDS - 1).map { it.toDoubleOrNull() ?: return@mapNotNull null }
        val bits = numbers[5].toInt()
        MotorwayArea(
            lat = numbers[1],
            lon = numbers[2],
            routeM = fromM + numbers[0],
            radiusM = numbers[3],
            services = numbers[4] > 0,
            offers = buildSet {
                if (bits and FOOD_BIT != 0) add(AreaOffer.FOOD)
                if (bits and FUEL_BIT != 0) add(AreaOffer.FUEL)
                if (bits and TOILETS_BIT != 0) add(AreaOffer.TOILETS)
            },
            name = f[6].trim(),
        )
    }

    /**
     * Whether the router drives at motorway or express road speed at [routeM]: an area next to a small road along the
     * motorway is not for that road.
     */
    fun onFastRoad(route: List<RoutePoint>, routeM: Double): Boolean {
        val i = route.indexOfFirst { it.distM >= routeM && it.distM > route.first().distM }
        if (i < 1) return false
        val seconds = route[i].timeS - route[i - 1].timeS
        return seconds > 0 && (route[i].distM - route[i - 1].distM) / seconds >= FAST_MPS
    }

    /**
     * [area] with a charge when one of [stations] is there and on the same side of the route: two areas often face
     * each other, closer than they are wide. The caller keeps the chargers worth a stop for this car.
     */
    fun withChargers(area: MotorwayArea, route: List<RoutePoint>, stations: List<ChargingStation>): MotorwayArea {
        val left = isLeft(route, area.routeM, area.lat, area.lon)
        val there = stations.any {
            Geo.distanceKm(area.lat, area.lon, it.lat, it.lon) * M_PER_KM <= area.reachM &&
                isLeft(route, area.routeM, it.lat, it.lon) == left
        }
        return if (there) area.copy(offers = area.offers + AreaOffer.CHARGE) else area
    }

    /** Side of the route near [routeM]; null when there is no route there. */
    private fun isLeft(route: List<RoutePoint>, routeM: Double, lat: Double, lon: Double): Boolean? =
        route.zipWithNext()
            .filter { (a, b) -> b.distM >= routeM - SIDE_WINDOW_M && a.distM <= routeM + SIDE_WINDOW_M }
            .mapNotNull { (a, b) -> sideOf(a, b, lat, lon) }
            .minByOrNull { it.m2 }
            ?.left

    private class Side(val m2: Double, val left: Boolean)

    /** Which side of [a]–[b] the place is on, and how far from it (squared); null for a segment without length. */
    private fun sideOf(a: RoutePoint, b: RoutePoint, lat: Double, lon: Double): Side? {
        val cosLat = cos(Math.toRadians(lat))
        val dx = (b.lon - a.lon) * EARTH_M_PER_DEG * cosLat
        val dy = (b.lat - a.lat) * EARTH_M_PER_DEG
        val px = (lon - a.lon) * EARTH_M_PER_DEG * cosLat
        val py = (lat - a.lat) * EARTH_M_PER_DEG
        val length2 = dx * dx + dy * dy
        if (length2 <= 0) return null
        val t = ((px * dx + py * dy) / length2).coerceIn(0.0, 1.0)
        val ex = px - t * dx
        val ey = py - t * dy
        return Side(ex * ex + ey * ey, dx * py - dy * px > 0)
    }

    /** Flat [lat, lon, routeM] per area, as the router takes them ([StationAccess.encode]). */
    fun encode(areas: List<MotorwayArea>): DoubleArray =
        areas.flatMap { listOf(it.lat, it.lon, it.routeM) }.toDoubleArray()

    /** What the router said of the areas asked: those a car on the route reaches, and those it had no time for. */
    class Checked(val reached: List<MotorwayArea>, val unanswered: List<MotorwayArea>)

    /** [flat] is [status, detourS, detourM] per area, null without an answer. */
    fun checked(asked: List<MotorwayArea>, flat: DoubleArray?): Checked {
        if (flat == null || flat.size < asked.size * ACCESS_FIELDS) return Checked(emptyList(), asked)
        fun status(i: Int) = StationAccess.Status.entries.getOrNull(flat[i * ACCESS_FIELDS].toInt())
        val reached = asked.filterIndexed { i, _ ->
            status(i) == StationAccess.Status.OK && flat[i * ACCESS_FIELDS + 1] <= MAX_DETOUR_S
        }
        return Checked(merged(reached), asked.filterIndexed { i, _ -> status(i) == StationAccess.Status.TIMEOUT })
    }

    /** In driving order, the areas closer than [SAME_PLACE_M] along the route made one. */
    private fun merged(areas: List<MotorwayArea>): List<MotorwayArea> {
        val out = ArrayList<MotorwayArea>()
        for (area in areas.sortedBy { it.routeM }) {
            val last = out.lastOrNull()
            if (last == null || abs(area.routeM - last.routeM) > SAME_PLACE_M) {
                out += area
                continue
            }
            // The service area gives its name and its place.
            val main = listOf(last, area).maxBy { (if (it.services) 2 else 0) + (if (it.name.isNotEmpty()) 1 else 0) }
            out[out.lastIndex] = main.copy(offers = last.offers + area.offers)
        }
        return out
    }

    /** 90 km/h: a motorway limited by works or a town still counts. */
    private const val FAST_MPS = 90 / 3.6 - 0.1
    private const val SIDE_WINDOW_M = 2_000.0
}
