package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoadEventsAheadTest {
    private fun event(
        id: String,
        category: String = "accident",
        closed: Boolean = false,
        certainty: RoadEvent.Certainty = RoadEvent.Certainty.CERTAIN,
        startS: Long? = 0,
    ) = RoadEvent(
        id, 1, "C", "DIR Nord", category, "", closed, certainty, RoadEvent.Status.ACTIVE, startS, null, "", "A16",
        "", null, listOf(GeoPoint(50.0, 2.0)), 900, "",
    )

    private fun select(
        vararg events: Pair<RoadEvent, Double>,
        nowS: Long = 1_000,
        arrivalS: Long? = 5_000,
    ): List<RoadEventAhead> {
        val onRoute = events.map { RoadEventOnRoute(it.first, it.second, 5.0) }
        return RoadEventsAhead.select(onRoute, 2_000.0, nowS, 2_200, arrivalS)
    }

    @Test
    fun onlyWhatIsAheadAndConcernsTheTripNearestFirst() {
        val found = select(
            event("far") to 9_000.0,
            event("passed") to 1_900.0,
            event("ended").copy(endS = 990) to 3_000.0,
            event("tonight", startS = 6_000) to 4_000.0,
            event("later", startS = 4_000) to 5_000.0,
        )
        assertEquals(listOf("later", "far"), found.map { it.event.id })
        assertEquals(listOf(RoadEventShown.PLANNED, RoadEventShown.CONFIRMED), found.map { it.shown })
        assertEquals(3_000.0, found[0].aheadM, 0.0)
    }

    @Test
    fun aPlannedEventStaysWhenTheArrivalIsUnknown() =
        assertEquals(1, select(event("tonight", startS = 6_000) to 4_000.0, arrivalS = null).size)

    @Test
    fun anAlertIsShownOnceThenAgainOnlyIfTheRoadCloses() {
        val alert = RoadEventAlert()
        assertEquals("a", alert.next(select(event("a") to 5_000.0), 1_000)?.event?.id)
        assertNull(alert.next(select(event("a") to 4_000.0), 1_100))
        assertEquals("a", alert.next(select(event("a", closed = true) to 4_000.0), 1_200)?.event?.id)
        assertNull(alert.next(select(event("a") to 4_000.0), 1_300))
        assertNull(alert.next(select(event("a", closed = true) to 4_000.0), 1_400))
    }

    @Test
    fun unconfirmedPlannedStaleFarOrMinorEventsMakeNoAlert() {
        val alert = RoadEventAlert()
        assertNull(alert.next(select(event("p", certainty = RoadEvent.Certainty.PROBABLE) to 5_000.0), 1_000))
        assertNull(alert.next(select(event("l", startS = 4_000) to 5_000.0), 1_000))
        assertNull(alert.next(select(event("s") to 5_000.0, nowS = 2_300), 2_300))
        assertNull(alert.next(select(event("f") to 13_000.0), 1_000))
        assertNull(alert.next(select(event("w", category = "works") to 5_000.0), 1_000))
        val closure = select(event("c", category = "lanes", closed = true) to 5_000.0)
        assertEquals("c", alert.next(closure, 1_000)?.event?.id)
    }

    @Test
    fun anEventOfTheOtherDirectionIsListedWithoutAnAlert() {
        val onRoute = RoadEventOnRoute(event("o"), 5_000.0, 5.0, sameWay = false)
        val found = RoadEventsAhead.select(listOf(onRoute), 0.0, 1_000, 2_200, null)
        assertEquals(false, found.single().sameWay)
        assertNull(RoadEventAlert().next(found, 1_000))
        val towards = RoadEventsAhead.select(listOf(onRoute.copy(sameWay = true)), 0.0, 1_000, 2_200, null)
        assertEquals("o", RoadEventAlert().next(towards, 1_000)?.event?.id)
    }

    @Test
    fun roadsAreNamedAsOnTheirSigns() = assertEquals(
        listOf("A16", "N20", "D1001", "A16", "Rocade"),
        listOf("A0016", "N0020", "D1001", "A16", "Rocade").map(RoadEventRules::roadName),
    )
}
