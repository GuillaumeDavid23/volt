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

    private fun resource(name: String) =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) { name }.use { it.readBytes() }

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
        assertEquals(Iso8601.parseMillis("2026-12-16T09:03:17.000+01:00"), e.observedMs)
        // "Uniquement de jour" is free text: kept, but the event is only UNCERTAIN inside its period.
        assertEquals(ValiditySchedule.Uninterpretable("Uniquement de jour"), e.schedule)
        assertEquals(Validity.UNCERTAIN, e.validityAt(1797408033000L + 60_000))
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
        assertEquals(180.0, d8.location.headingDeg!!, 0.0)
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
        assertEquals(Iso8601.parseMillis("2026-12-16T09:18:00.000+01:00"), m.publishedAtMs)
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
        assertEquals("A16", RoadRefs.normalise("A0016"))
        assertEquals("N25", RoadRefs.normalise("RN 25"))
        assertEquals("N1", RoadRefs.normalise("N0001"))
        assertEquals("D8", RoadRefs.normalise("d 8"))
        assertEquals("N7A", RoadRefs.normalise("N0007A"))
        assertEquals("ROCADE", RoadRefs.normalise("Rocade"))
        assertNull(RoadRefs.normalise(" "))
    }

    @Test
    fun siteTableAndLambert93() {
        val origin = Lambert93.toWgs84(700_000.0, 6_600_000.0)
        assertEquals(46.5, origin.lat, 1e-7)
        assertEquals(3.0, origin.lon, 1e-7)

        val text = resource("dir_sites_sample.csv").toString(Charsets.UTF_8)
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

    @Test
    fun aStationPointsTheWayOfItsTraffic() {
        // MB631.B8 is on the G carriageway, northbound: its traffic runs from the end post to the start post.
        val a620 = DirSiteTable.parse(resource("dir_sites_sample.csv").toString(Charsets.UTF_8)).getValue("MB631.B8")
        assertTrue(a620.points[1].lat > a620.points[0].lat)

        val south = GeoPoint(45.0, 4.0)
        val north = GeoPoint(45.01, 4.0)
        assertEquals(true, DirSiteTable.withTraffic("69PR12D", "SUD_NORD", south, north))
        assertEquals(false, DirSiteTable.withTraffic("69PR12G", "NORD_SUD", south, north))
        // The two disagree: no carriageway.
        assertNull(DirSiteTable.withTraffic("69PR12D", "NORD_SUD", south, north))
        // No side: the compass decides, unless the section runs across it.
        assertEquals(false, DirSiteTable.withTraffic("", "NORD_SUD", south, north))
        assertNull(DirSiteTable.withTraffic("", "EST_OUEST", south, north))
        assertNull(DirSiteTable.withTraffic("", "", south, north))
        // No compass: the side decides.
        assertEquals(true, DirSiteTable.withTraffic("13PR4D", "", south, north))
    }

    @Test
    fun bothCarriagewaysOfOneSectionPointOppositeWays() {
        val csv = """
            code_pme;source;source_2;code_insee_commune;axe;pr_debut;abscisse_debut;pr_fin;abscisse_fin;sens_gestionnaire;sens_cardinal;sens_migratoire;sens_giratoire;longueur;nb_voies;x_deb;y_deb;x_fin;y_fin;code_traficolor
            G1;DIRCE;;69123;N346;69PR1G;0;69PR2G;0;1;NORD_SUD;S;;1000;2;850000;6520000;850000;6521000;
            D1;DIRCE;;69123;N346;69PR1D;0;69PR2D;0;1;SUD_NORD;N;;1000;2;850000;6520000;850000;6521000;
        """.trimIndent()
        val sites = DirSiteTable.parse(csv)
        val g = sites.getValue("G1")
        val d = sites.getValue("D1")
        assertEquals(EventDirection.ALONG, g.direction)
        assertEquals(EventDirection.ALONG, d.direction)
        assertTrue(g.points[1].lat < g.points[0].lat)
        assertTrue(d.points[1].lat > d.points[0].lat)
    }

    // --- format robustness and certainty ------------------------------------------------------------

    private fun situation(record: String, publicationType: String = "SituationPublication") = """
        <d2LogicalModel xmlns="http://datex2.eu/schema/2/2_0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
          <payloadPublication xsi:type="$publicationType">
            <publicationTime>2026-12-16T09:00:00+01:00</publicationTime>
            <situation id="S1"><situationRecord xsi:type="RoadOrCarriagewayOrLaneManagement" id="R1">
              $record
              <validity><validityStatus>definedByValidityTimeSpec</validityStatus>
                <validityTimeSpecification><overallStartTime>2026-12-16T00:00:00+01:00</overallStartTime>
                  VALID_PERIOD
                </validityTimeSpecification></validity>
              <groupOfLocations xsi:type="Point"><tpegPointLocation><tpegDirection>northBound</tpegDirection>
                <point><pointCoordinates><latitude>50.0</latitude><longitude>2.0</longitude></pointCoordinates></point>
              </tpegPointLocation></groupOfLocations>
              <roadOrCarriagewayOrLaneManagementType>roadClosed</roadOrCarriagewayOrLaneManagementType>
            </situationRecord></situation>
          </payloadPublication>
        </d2LogicalModel>
    """.trimIndent()

    private fun parse(xml: String) = Datex2Parser.parseSituations(xml.toByteArray(), source)

    @Test
    fun missingOrUnknownProbabilityIsUnknownNotCertain() {
        val absent = parse(situation("").replace("VALID_PERIOD", "")).events.single()
        assertEquals(EventCertainty.UNKNOWN, absent.certainty)
        val odd =
            parse(situation("<probabilityOfOccurrence>maybe</probabilityOfOccurrence>").replace("VALID_PERIOD", ""))
        assertEquals(EventCertainty.UNKNOWN, odd.events.single().certainty)
    }

    @Test
    fun recurringScheduleIsInterpretedInParisTime() {
        val period = """<validPeriod><recurringTimePeriodOfDay xsi:type="TimePeriodByHour">
            <startTimeOfPeriod>21:00:00</startTimeOfPeriod><endTimeOfPeriod>06:00:00</endTimeOfPeriod>
            </recurringTimePeriodOfDay><recurringDayWeekMonthPeriod><applicableDay>monday</applicableDay>
            </recurringDayWeekMonthPeriod></validPeriod>"""
        val e = parse(
            situation("<probabilityOfOccurrence>certain</probabilityOfOccurrence>").replace("VALID_PERIOD", period),
        )
            .events.single()
        assertTrue(e.schedule is ValiditySchedule.Recurring)
        // 2026-12-21 is a Monday. Night works: Monday 22:00 and Tuesday 03:00 active, Monday 12:00 not.
        assertEquals(Validity.ACTIVE, e.validityAt(Iso8601.parseMillis("2026-12-21T22:00:00+01:00")!!))
        assertEquals(Validity.ACTIVE, e.validityAt(Iso8601.parseMillis("2026-12-22T03:00:00+01:00")!!))
        assertEquals(Validity.INACTIVE, e.validityAt(Iso8601.parseMillis("2026-12-21T12:00:00+01:00")!!))
        assertEquals(Validity.INACTIVE, e.validityAt(Iso8601.parseMillis("2026-12-22T22:00:00+01:00")!!))
    }

    @Test
    fun exceptionPeriodMakesTheScheduleUninterpretable() {
        val period = "<exceptionPeriod><periodName><values><value lang=\"fr\">week-end</value></values>" +
            "</periodName></exceptionPeriod>"
        val e = parse(situation("").replace("VALID_PERIOD", period)).events.single()
        assertEquals(ValiditySchedule.Uninterpretable("week-end"), e.schedule)
    }

    @Test(expected = TrafficFormatException::class)
    fun truncatedFileIsRejected() {
        val bytes = resource("datex2_situations_sample.xml")
        Datex2Parser.parseSituations(bytes.copyOf(bytes.size / 2), source)
    }

    @Test(expected = TrafficFormatException::class)
    fun wrongPublicationTypeIsRejected() {
        Datex2Parser.parseSituations(resource("datex2_speeds_sample.xml"), source)
    }

    @Test(expected = TrafficFormatException::class)
    fun htmlErrorPageIsRejected() {
        Datex2Parser.parseMeasurements("<html><body>502 Bad Gateway</body></html>".toByteArray())
    }

    @Test(expected = TrafficFormatException::class)
    fun externalEntitiesAreRefused() {
        val xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]>" +
            situation("&x;").replace("VALID_PERIOD", "").substringAfter("?>")
        Datex2Parser.parseSituations(xxe.toByteArray(), source)
    }

    @Test(expected = TrafficFormatException::class)
    fun oversizedInputIsRefused() {
        Datex2Parser.parseMeasurements(ByteArray(Datex2Parser.MAX_BYTES + 1))
    }

    @Test
    fun cappedReaderStopsGzipBombs() {
        val zeros = java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(zeros).use { it.write(ByteArray(1_000_000)) }
        val gz = java.util.zip.GZIPInputStream(zeros.toByteArray().inputStream())
        try {
            UrlConnectionHttpFetcher.readCapped(gz, 100_000)
            org.junit.Assert.fail("expected IOException")
        } catch (_: java.io.IOException) {
            // expected: the decompressed size is checked, not the compressed one
        }
    }
}
