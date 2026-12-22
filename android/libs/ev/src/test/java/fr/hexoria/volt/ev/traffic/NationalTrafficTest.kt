package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NationalTrafficTest {
    private val header = "#volt-traffic-1\tproduced_s=1000\n" + NationalTrafficFile.COLUMNS.joinToString("\t") + "\n"

    @Suppress("LongParameterList")
    private fun line(
        id: String,
        closed: String = "0",
        certainty: String = "certain",
        status: String = "active",
        start: String = "900",
        end: String = "",
        points: String = "50.00000,1.80000",
    ) = listOf(
        id, "3", "bf-b", "DIR Nord", "lanes", "roadClosed", closed, certainty, status, start, end, "high", "A0016",
        "northBound", "1", points, "950", "près de Abbeville",
    ).joinToString("\t")

    @Test
    fun readsTheRelayFormat() {
        val f = NationalTrafficFile.parse(header + line("a") + "\n" + line("b", closed = "1") + "\n")
        assertEquals(1000L, f.producedS)
        assertEquals(listOf("a", "b"), f.events.map { it.id })
        val b = f.events[1]
        assertTrue(b.closed)
        assertEquals(RoadEvent.Certainty.CERTAIN, b.certainty)
        assertEquals(1, b.lanesRestricted)
        assertEquals(GeoPoint(50.0, 1.8), b.points.single())
    }

    @Test
    fun rejectsAnotherFormatAndSkipsBrokenLines() {
        assertThrows(IllegalArgumentException::class.java) {
            NationalTrafficFile.parse("#volt-traffic-2\tproduced_s=1\n")
        }
        assertThrows(IllegalArgumentException::class.java) { NationalTrafficFile.parse("#volt-traffic-1\n") }
        val f = NationalTrafficFile.parse(header + "too\tshort\n" + line("x", points = "nope") + "\n" + line("ok"))
        assertEquals(listOf("ok"), f.events.map { it.id })
    }

    @Test
    fun shownNeverOverstates() {
        val f = NationalTrafficFile.parse(
            header + listOf(
                line("c"),
                line("u", certainty = "probable"),
                line("p", start = "2000"),
                line("s", status = "suspended"),
                line("e", end = "999"),
            ).joinToString("\n"),
        )
        val at = f.events.associate { it.id to RoadEventRules.shown(it, nowS = 1000, validUntilS = 2200) }
        assertEquals(RoadEventShown.CONFIRMED, at["c"])
        assertEquals(RoadEventShown.UNCONFIRMED, at["u"])
        assertEquals(RoadEventShown.PLANNED, at["p"])
        assertEquals(RoadEventShown.HIDDEN, at["s"])
        assertEquals(RoadEventShown.HIDDEN, at["e"])
        assertEquals(RoadEventShown.STALE, RoadEventRules.shown(f.events[0], nowS = 2300, validUntilS = 2200))
        assertEquals(RoadEventShown.PLANNED, RoadEventRules.shown(f.events[2], nowS = 1500, validUntilS = 2200))
    }

    @Test
    fun projectsOnTheRouteAndKeepsCrossingClosuresOff() {
        // Route going north along lon 1.8 for about 11 km.
        val route = listOf(GeoPoint(50.0, 1.8), GeoPoint(50.1, 1.8))
        val f = NationalTrafficFile.parse(
            header + listOf(
                line("onRoute", points = "50.05000,1.80030"),
                line("far", points = "50.05000,1.81000"),
                line("crossingClosure", closed = "1", points = "50.02000,1.79000|50.02000,1.81000"),
                line("alongClosure", closed = "1", points = "50.08000,1.80010|50.09000,1.80010"),
            ).joinToString("\n"),
        )
        val found = RoadEventsAlongRoute(route).find(f.events)
        assertEquals(listOf("onRoute", "alongClosure"), found.map { it.event.id })
        assertEquals(5566.0, found[0].routeM, 30.0)
        assertTrue(found[0].offRouteM < 30.0)
    }

    @Test
    fun directionComparedWithTheRouteHeading() {
        val north = listOf(GeoPoint(50.0, 1.8), GeoPoint(50.1, 1.8))
        fun way(direction: String): Boolean? {
            val text = header + line("e", points = "50.05000,1.80010").replace("northBound", direction)
            return RoadEventsAlongRoute(north).find(NationalTrafficFile.parse(text).events).single().sameWay
        }
        assertEquals(true, way("northBound"))
        assertEquals(false, way("southBound"))
        assertEquals(null, way("eastBound"))
        assertEquals(true, way("bothWays"))
        assertEquals(null, way("positive"))
    }

    @Test
    fun attributionNamesProducer() {
        val e = NationalTrafficFile.parse(header + line("a")).events.single()
        assertEquals("Information fournie par DIR Nord · 19:42", RoadEventRules.attribution(e, "19:42"))
    }

    @Test
    fun mapMarks() {
        val lanes = NationalTrafficFile.parse(header + line("a")).events.single()
        assertEquals(RoadEventMark.LANES, RoadEventMark.of(lanes))
        assertEquals(RoadEventMark.CLOSURE, RoadEventMark.of(lanes.copy(closed = true)))
        assertEquals(RoadEventMark.CONGESTION, RoadEventMark.of(lanes.copy(category = "queue")))
        assertEquals(RoadEventMark.HAZARD, RoadEventMark.of(lanes.copy(category = "winter")))
        assertEquals(null, RoadEventMark.of(lanes.copy(category = "service")))
        assertEquals(listOf(0, 1, 2, 3, null), RoadEventShown.entries.map(RoadEventMark::stateCode))
    }
}
