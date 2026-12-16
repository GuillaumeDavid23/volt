package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fixtures are unmodified records of the Bison Futé DIR feeds downloaded on 16/12/2026
 * (Licence Ouverte 2.0, source: Bison Futé / DIR, transport.data.gouv.fr).
 */
class Datex2ParserTest {
    private val source = BisonFuteDirProvider().source

    private fun resource(name: String) = checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) { name }

    private fun situations() = Datex2Parser.parseSituations(resource("datex2_situations_sample.xml"), source)

    @Test
    fun suspendedRecordsAreSkipped() {
        // 8 records in the fixture, 3 of them `suspended`.
        assertEquals(5, situations().events.size)
        assertTrue(situations().events.none { it.id.startsWith("261214-001006") })
    }

    @Test
    fun linearRoadworksOnA16() {
        val e = situations().events.single { it.id == "261216-000693-1" }
        assertEquals(TrafficEventType.ROADWORKS, e.type)
        assertEquals(EventCertainty.CERTAIN, e.certainty)
        assertEquals("A16", e.location.roadRef)
        assertEquals(EventDirection.ALONG, e.location.direction)
        assertEquals(GeoPoint(50.934986, 1.9813974), e.location.points[0])
        assertEquals(GeoPoint(50.934483, 1.9863433), e.location.points[1])
        assertEquals(1797408033000L, e.startMs)
        assertNull(e.endMs)
        assertTrue(e.description!!.contains("De Paris vers Belgique"))
        assertEquals(source, e.source)
    }

    @Test
    fun closuresAndDirections() {
        val events = situations().events
        val n22 = events.single { it.id == "261030-010514-1" }
        assertEquals(TrafficEventType.CLOSURE, n22.type)
        assertEquals("N22", n22.location.roadRef)
        assertEquals(EventDirection.BOTH, n22.location.direction)

        val d8 = events.single { it.id == "260805-000596-2" }
        assertEquals(TrafficEventType.CLOSURE, d8.type)
        assertFalse(d8.location.isLinear)
        assertEquals("D8", d8.location.roadRef)
        assertEquals(EventDirection.UNKNOWN, d8.location.direction)
        assertEquals(TrafficEventType.OBSTRUCTION, events.single { it.id == "260805-000596-1" }.type)
    }

    @Test
    fun endedEventIsNotActive() {
        val rerouting = situations().events.single { it.id == "261030-010514-2" }
        val published = checkNotNull(situations().publishedAtMs)
        assertFalse(rerouting.isActiveAt(published))
        assertTrue(situations().events.single { it.id == "261216-000693-1" }.isActiveAt(published))
    }

    @Test
    fun speedsWithoutVehiclesAreNotZeroSpeed() {
        val m = Datex2Parser.parseMeasurements(resource("datex2_speeds_sample.xml"))
        // MB631.B8 reports speed 0 with flow 0: no vehicle measured, not a standstill.
        assertEquals(listOf("MUM76.h1", "A0001011200"), m.values.map { it.siteId })
        assertEquals(109.0, m.values[0].speedKmh, 0.0)
        assertEquals(3620, m.values[1].flowVehPerHour)
    }

    @Test
    fun iso8601() {
        assertEquals(1797408215821L, Iso8601.parseMillis("2026-12-16T09:03:35.821+01:00"))
        assertEquals(-14182940000L, Iso8601.parseMillis("1969-07-20T20:17:40Z"))
        assertEquals(
            Iso8601.parseMillis("2026-12-16T08:03:35.821Z"),
            Iso8601.parseMillis("2026-12-16T09:03:35.821+0100"),
        )
        assertNull(Iso8601.parseMillis("16/12/2026"))
    }

    @Test
    fun roadRefs() {
        assertEquals("A16", Datex2Parser.normaliseRoadRef("A0016"))
        assertEquals("N25", Datex2Parser.normaliseRoadRef("RN 25"))
        assertEquals("N1", Datex2Parser.normaliseRoadRef("N0001"))
        assertEquals("D8", Datex2Parser.normaliseRoadRef("d 8"))
        assertEquals("N7A", Datex2Parser.normaliseRoadRef("N0007A"))
        assertEquals("ROCADE", Datex2Parser.normaliseRoadRef("Rocade"))
        assertNull(Datex2Parser.normaliseRoadRef(" "))
    }

    @Test
    fun siteTableAndLambert93() {
        val origin = Lambert93.toWgs84(700_000.0, 6_600_000.0)
        assertEquals(46.5, origin.lat, 1e-7)
        assertEquals(3.0, origin.lon, 1e-7)

        val text = resource("dir_sites_sample.csv").readBytes().toString(Charsets.UTF_8)
        val sites = DirSiteTable.parse(text)
        // The DIR Nord-Ouest and DIR Nord stations of the sample have no coordinates.
        assertEquals(setOf("MB631.B8"), sites.keys)
        val a620 = sites.getValue("MB631.B8")
        assertEquals("A620", a620.roadRef)
        assertEquals(EventDirection.ALONG, a620.direction)
        // Toulouse ring road.
        assertEquals(43.6, a620.points[0].lat, 0.15)
        assertEquals(1.4, a620.points[0].lon, 0.15)
    }
}
