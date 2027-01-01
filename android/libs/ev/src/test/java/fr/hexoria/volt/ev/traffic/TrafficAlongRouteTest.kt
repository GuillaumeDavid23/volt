package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.RoutePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficAlongRouteTest {
    private val source = TrafficSource("test", "Test", "LO 2.0")
    private val t0 = 1_765_000_000_000L
    private val hour = 3_600_000L

    // Straight route northwards along lon 2.0, from lat 50.0 to 50.1 (~11.1 km).
    private val route = TrafficAlongRoute(
        listOf(RoutePoint(50.0, 2.0, 0.0, 0.0), RoutePoint(50.1, 2.0, 11_132.0, 600.0)),
    )

    private fun event(id: String, vararg points: GeoPoint, endMs: Long? = null, versionMs: Long = t0) = TrafficEvent(
        id,
        TrafficEventType.CLOSURE,
        EventCertainty.CERTAIN,
        TrafficLocation(points.toList(), "N1", EventDirection.BOTH),
        t0 - hour,
        endMs,
        versionMs,
        null,
        source,
    )

    @Test
    fun placesNearbyEventsInRouteOrderAndDropsFarOnes() {
        val placed = route.place(
            listOf(
                event("far", GeoPoint(50.05, 2.01)), // ~715 m east of the route
                event("late", GeoPoint(50.08, 2.0005)),
                event("early", GeoPoint(50.02, 1.9995)),
            ),
            t0,
        )
        assertEquals(listOf("early", "late"), placed.map { it.event.id })
        assertEquals(2_226.0, placed[0].routeM, 5.0)
        assertTrue(placed[0].offRouteM in 30.0..40.0)
    }

    @Test
    fun linearEventIsPlacedAtItsFirstPointOnTheRoute() {
        val placed = route.place(listOf(event("works", GeoPoint(50.06, 2.0), GeoPoint(50.03, 2.0))), t0)
        assertEquals(3_340.0, placed.single().routeM, 5.0)
    }

    @Test
    fun endedEventsAreLeftOut() {
        assertTrue(route.place(listOf(event("old", GeoPoint(50.02, 2.0), endMs = t0 - 1)), t0).isEmpty())
    }

    @Test
    fun openEndedEventSilentForMonthsIsLeftOut() {
        val day = 24 * hour
        val silent = event("silent", GeoPoint(50.02, 2.0), versionMs = t0 - 61 * day)
        val recent = event("recent", GeoPoint(50.03, 2.0), versionMs = t0 - 59 * day)
        val withEnd = event("withEnd", GeoPoint(50.04, 2.0), endMs = t0 + day, versionMs = t0 - 200 * day)
        assertEquals(listOf("recent", "withEnd"), route.place(listOf(silent, recent, withEnd), t0).map { it.event.id })
    }
}
