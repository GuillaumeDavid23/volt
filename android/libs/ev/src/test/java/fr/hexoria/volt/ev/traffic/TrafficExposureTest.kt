package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrafficExposureTest {
    private fun event(category: String, vararg points: GeoPoint) = RoadEvent(
        id = category + points.size,
        version = 1,
        source = "b",
        producer = "",
        category = category,
        kind = "",
        closed = false,
        certainty = RoadEvent.Certainty.CERTAIN,
        status = RoadEvent.Status.ACTIVE,
        startS = null,
        endS = null,
        severity = "",
        road = "A1",
        direction = "",
        lanesRestricted = null,
        points = points.toList(),
        observedS = null,
        location = "",
    )

    private fun ahead(
        category: String,
        km: Double,
        lengthKm: Double?,
        shown: RoadEventShown = RoadEventShown.CONFIRMED,
        sameWay: Boolean? = null,
    ) = RoadEventAhead(event(category), shown, km * 1000, sameWay, lengthKm?.times(1000))

    @Test
    fun overlappingJamsAreCountedOnce() {
        val e = TrafficExposure.of(
            listOf(ahead("queue", 10.0, 4.0), ahead("works", 12.0, 5.0), ahead("lanes", 13.0, 1.0)),
        )
        assertEquals(3, e.events)
        assertEquals(7.0, e.km, 1e-9)
        assertEquals(0, e.withoutLength)
    }

    @Test
    fun anUnknownLengthStaysUnknown() {
        val e = TrafficExposure.of(listOf(ahead("accident", 5.0, null)))
        assertEquals(TrafficExposure(1, 0.0, 1), e)
    }

    @Test
    fun whatIsNotHappeningHereAndNowIsLeftOut() {
        val e = TrafficExposure.of(
            listOf(
                ahead("queue", 1.0, 2.0, RoadEventShown.PLANNED),
                ahead("queue", 1.0, 2.0, RoadEventShown.STALE),
                ahead("queue", 1.0, 2.0, RoadEventShown.UNCONFIRMED),
                ahead("queue", 1.0, 2.0, sameWay = false),
                ahead("weather", 1.0, 2.0),
            ),
        )
        assertEquals(TrafficExposure(0, 0.0, 0), e)
    }

    @Test
    fun theLengthFollowsTheRoute() {
        // Made-up straight road due east on the equator: 0.01 degree is 1 113 m.
        val route = RoadEventsAlongRoute(listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.1)))
        val found = route.find(
            listOf(
                event("queue", GeoPoint(0.0, 0.05), GeoPoint(0.0, 0.02)),
                event("accident", GeoPoint(0.0, 0.03)),
            ),
        )
        assertEquals(3339.6, found.first().lengthM!!, 1.0)
        assertEquals(2226.4, found.first().routeM, 1.0)
        assertNull(found.last().lengthM)
    }
}
