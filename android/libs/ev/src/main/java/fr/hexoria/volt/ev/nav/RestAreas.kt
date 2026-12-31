package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.RouteCorridor
import kotlin.math.cos

/** A rest area, or a service area ([services]), of the map (OpenStreetMap). [name] is null when the map has none. */
data class RestArea(val lat: Double, val lon: Double, val services: Boolean, val name: String?) {
    companion object {
        private const val FIELDS = 4

        /** Reads a line of the engine: « services (0/1), lat, lon, name », tab separated. */
        fun parse(line: String): RestArea? {
            val f = line.split('\t', limit = FIELDS)
            if (f.size < FIELDS) return null
            val lat = f[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            val lon = f[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
            return RestArea(lat, lon, f[0] == "1", f[3].trim().ifEmpty { null })
        }
    }
}

/** [area] on the driver's side of the route, which passes it at [routeKm]. */
data class RestAreaOnRoute(val area: RestArea, val routeKm: Double)

/** A box of the map, from its south west to its north east corner. */
data class MapBox(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * The rest areas a driver on a motorway will pass on their own side. Geometry only: the map says where an area is, not
 * which carriageway leads to it, so one across the road is left out and nothing is said of what is open there.
 */
object RestAreas {
    /** How far ahead the next one is shown: about ten minutes at motorway speed. VoltNav's choice. */
    const val SHOWN_KM = 20.0

    /** The road to an area leaves the motorway before it: past that point it is no longer announced. */
    private const val EXIT_KM = 0.7

    /** Centre of an area to the motorway it serves; the largest service areas are some 300 m deep. */
    private const val MAX_OFF_M = 400.0

    /** An area drawn over both carriageways has its centre on the road: either side leads to it. */
    private const val BOTH_SIDES_M = 25.0

    /** Rest area and service area of the same place, or an area mapped twice. */
    private const val SAME_PLACE_KM = 0.6
    private const val BOX_KM = 5.0

    /** Those of [areas] on the driver's side of the fast roads of [route], in the order they are passed. */
    fun along(route: RouteCorridor, areas: Collection<RestArea>, drivesOnRight: Boolean = true): List<RestAreaOnRoute> {
        val passed = areas.toSet().mapNotNull { area ->
            val pass = route.closestPass(area.lat, area.lon) ?: return@mapNotNull null
            val oncoming = pass.offM > BOTH_SIDES_M && pass.left == drivesOnRight
            RestAreaOnRoute(area, pass.km).takeIf { pass.onFastRoad && pass.offM <= MAX_OFF_M && !oncoming }
        }.sortedBy { it.routeKm }
        return passed.fold(emptyList()) { kept, next ->
            val last = kept.lastOrNull()?.takeIf { next.routeKm - it.routeKm < SAME_PLACE_KM }
            when {
                last == null -> kept + next
                better(next.area, last.area) -> kept.dropLast(1) + next
                else -> kept
            }
        }
    }

    /** Which one to name for the same place: a named one, then the service area. */
    private fun better(a: RestArea, b: RestArea): Boolean =
        if ((a.name == null) != (b.name == null)) a.name != null else a.services && !b.services

    /** The next one from [travelledKm] and the km to its exit, null without any within [SHOWN_KM]. */
    fun next(along: List<RestAreaOnRoute>, travelledKm: Double): Pair<RestArea, Double>? =
        along.firstOrNull { it.routeKm - EXIT_KM > travelledKm }
            ?.let { it.area to it.routeKm - EXIT_KM - travelledKm }
            ?.takeIf { (_, km) -> km <= SHOWN_KM }

    /** Boxes covering [route] from [fromKm] to [toKm], with the room an area may be off it. */
    fun boxes(route: RouteCorridor, fromKm: Double, toKm: Double): List<MapBox> {
        val parts = route.pointsBetween(fromKm, toKm).groupBy { (it.distM / M_PER_KM / BOX_KM).toInt() }.values.toList()
        return parts.mapIndexed { i, part ->
            // Up to the first point of the next box: nothing is left out between them.
            val all = part + listOfNotNull(parts.getOrNull(i + 1)?.first())
            val latRoom = MAX_OFF_M / M_PER_KM / Geo.KM_PER_DEGREE_LAT
            val lonRoom = latRoom / cos(Math.toRadians(part.first().lat)).coerceAtLeast(MIN_COS)
            MapBox(
                all.minOf { it.lat } - latRoom,
                all.minOf { it.lon } - lonRoom,
                all.maxOf { it.lat } + latRoom,
                all.maxOf { it.lon } + lonRoom,
            )
        }
    }

    private const val M_PER_KM = 1000.0
    private const val MIN_COS = 0.1
}
