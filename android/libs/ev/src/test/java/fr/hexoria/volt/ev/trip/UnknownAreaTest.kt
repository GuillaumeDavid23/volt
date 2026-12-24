package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.RouteSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnknownAreaTest {
    private val route = List(100) { RouteSegment(1.0, 90.0, lat = 0.0, lon = it / 100.0) }
    private val samples = UnknownArea.samples(route)

    private fun area(region: (km: Int) -> String) = UnknownArea.of(route, samples, samples.map(region), setOf("France"))

    @Test
    fun aRouteAtHomeIsKnown() {
        assertEquals(50, samples.size)
        assertNull(area { "France_Picardie_Somme" })
    }

    @Test
    fun theStretchBeyondTheBorderIsMeasured() {
        val found = area { if (it < 60) "France_Nord" else "Belgium_West Flanders" }!!
        assertEquals(40.0, found.km, 1e-9)
        assertEquals(60.0, found.fromKm, 1e-9)
    }

    @Test
    fun aRouteThatComesBackCountsOnlyWhatIsAbroad() {
        assertEquals(20.0, area { if (it in 40..59) "Luxembourg" else "France_Moselle" }!!.km, 1e-9)
    }

    @Test
    fun aFewKilometresAbroadOrAPlaceWithoutRegionSayNothing() {
        assertNull(area { if (it in 40..43) "Germany_Saarland" else "France_Moselle" })
        assertNull(area { if (it in 40..80) "" else "France_Nord" })
    }

    @Test
    fun aRouteWithoutCoordinatesSaysNothing() {
        val blind = List(30) { RouteSegment(1.0, 90.0) }
        assertEquals(emptyList<Int>(), UnknownArea.samples(blind))
        assertNull(UnknownArea.of(blind, emptyList(), emptyList(), setOf("France")))
    }
}
