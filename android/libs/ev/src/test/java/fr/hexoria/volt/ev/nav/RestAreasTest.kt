package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestAreasTest {
    /** Due north along lon 2.0 for 100 km, a point every 100 m, at [kmh]. */
    private fun north(kmh: Double = 130.0) = RouteCorridor(
        (0..1000).map { RoutePoint(latAt(it / 10.0), 2.0, it * 100.0, it * 360.0 / kmh) },
    )

    private fun latAt(km: Double) = 47.0 + km / Geo.KM_PER_DEGREE_LAT

    private fun area(km: Double, eastM: Double, name: String? = null, services: Boolean = false): RestArea {
        val lat = latAt(km)
        val lon = 2.0 + eastM / 1000.0 / Geo.KM_PER_DEGREE_LAT / Math.cos(Math.toRadians(lat))
        return RestArea(lat, lon, services, name)
    }

    private fun names(route: RouteCorridor, vararg areas: RestArea, right: Boolean = true) =
        RestAreas.along(route, areas.toList(), right).map { it.area.name }

    @Test
    fun readsALineOfTheEngine() {
        assertEquals(RestArea(47.5, 2.25, true, "Aire du Test"), RestArea.parse("1\t47.5\t2.25\tAire du Test"))
        assertEquals(RestArea(47.5, 2.25, false, null), RestArea.parse("0\t47.5\t2.25\t"))
        listOf("", "1\t47.5", "1\tx\t2.0\tA", "1\t47.5\tNaN\tA").forEach { assertNull(it, RestArea.parse(it)) }
    }

    @Test
    fun onlyTheDriversSideOfAMotorwayCounts() {
        val right = area(20.0, 150.0, "right")
        val left = area(30.0, -150.0, "left")
        val over = area(40.0, -10.0, "over the road")
        val far = area(50.0, 900.0, "far")
        assertEquals(listOf("right", "over the road"), names(north(), left, far, over, right))
        assertEquals(listOf("left", "over the road"), names(north(), right, left, over, right = false))
        assertTrue(names(north(50.0), right, over).isEmpty())
    }

    @Test
    fun onePlaceIsSaidOnce() {
        val rest = area(20.0, 100.0, "Aire du Test")
        val services = area(20.2, 120.0, "Aire du Test", services = true)
        val unnamed = area(20.3, 120.0, null, services = true)
        assertEquals(listOf(services), RestAreas.along(north(), listOf(rest, unnamed, services, rest)).map { it.area })
        assertEquals(listOf(rest), RestAreas.along(north(), listOf(rest, unnamed)).map { it.area })
    }

    @Test
    fun theNextOneIsShownFromTwentyKmUntilItsExit() {
        val along = RestAreas.along(north(), listOf(area(30.0, 100.0, "a"), area(60.0, 100.0, "b")))
        assertNull(RestAreas.next(along, 5.0))
        val (next, km) = RestAreas.next(along, 15.0)!!
        assertEquals("a", next.name)
        assertEquals(14.3, km, 0.1)
        assertNull("past the exit of a, b is still far", RestAreas.next(along, 29.5))
        assertEquals("b", RestAreas.next(along, 45.0)!!.first.name)
        assertNull(RestAreas.next(along, 70.0))
    }

    @Test
    fun theBoxesCoverTheStretchWithoutAHole() {
        val boxes = RestAreas.boxes(north(), 10.0, 40.0)
        for (tenth in 100..400) {
            for (eastM in listOf(-390.0, 0.0, 390.0)) {
                val a = area(tenth / 10.0, eastM)
                assertTrue(
                    "$tenth $eastM",
                    boxes.any { a.lat in it.south..it.north && a.lon in it.west..it.east },
                )
            }
        }
        assertTrue(boxes.size in 6..8)
        assertTrue(RestAreas.boxes(north(), 200.0, 240.0).isEmpty())
    }
}
