package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.traffic.FakeRoadGraph.Companion.at
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dual-carriageway A16 (one-way eastbound and westbound, 25 m apart, OSM ref "A 16;E 402") with a
 * parallel two-way D940 40 m to the north: the classic case where a careless matcher puts the event
 * on the wrong road.
 */
class TrafficEngineTest {
    private val graph = FakeRoadGraph()
    private val east = graph.road(
        "A 16;E 402",
        true,
        at(0.0, 0.0),
        at(500.0, 0.0),
        at(1000.0, 0.0),
        at(1500.0, 0.0),
        at(2000.0, 0.0),
    )
    private val west = graph.road(
        "A 16;E 402",
        true,
        at(2000.0, -25.0),
        at(1500.0, -25.0),
        at(1000.0, -25.0),
        at(500.0, -25.0),
        at(0.0, -25.0),
    )
    private val d940 = graph.road("D940", false, at(0.0, 40.0), at(1000.0, 40.0), at(2000.0, 40.0))
    private val matcher = TrafficMatcher(graph)
    private val source = TrafficSource("test", "Test", "Licence Ouverte 2.0")

    private val t0 = 1_797_408_000_000L
    private val minute = FreshnessPolicy.MINUTE
    private val hour = FreshnessPolicy.HOUR
    private val feed = FeedTimes(publishedAtMs = t0, changedAtMs = t0, checkedAtMs = t0)

    private fun linear(direction: EventDirection, ref: String? = "A16") =
        TrafficLocation(listOf(at(400.0, 5.0), at(1600.0, 5.0)), ref, direction)

    private fun event(
        type: TrafficEventType,
        location: TrafficLocation = linear(EventDirection.ALONG),
        certainty: EventCertainty = EventCertainty.CERTAIN,
        schedule: ValiditySchedule = ValiditySchedule.Continuous,
        observedMs: Long? = t0,
    ) = TrafficEvent("e-$type", type, certainty, location, t0 - hour, null, t0, null, source, observedMs, schedule)

    private fun overlay(
        vararg events: TrafficEvent,
        speeds: List<SpeedObservation> = emptyList(),
        sites: Map<String, TrafficLocation> = emptyMap(),
        eventsFeed: FeedTimes = feed,
    ) = TrafficOverlay.build(
        listOf(TrafficSnapshot(source, eventsFeed, feed, events.toList(), speeds)),
        mapOf(source.providerId to sites),
        matcher,
    )

    private val eastEdge get() = graph.keys(east, true).first()
    private val westEdge get() = graph.keys(west, true).first()

    // --- map-matching -------------------------------------------------------------------------------

    @Test
    fun directedEventStaysOnItsCarriageway() {
        val r = matcher.match(linear(EventDirection.ALONG)) as MatchResult.Matched
        assertEquals(MatchConfidence.HIGH, r.confidence)
        assertEquals(graph.keys(east, true), r.edges)
    }

    @Test
    fun bothDirectionsCoverBothCarriageways() {
        val r = matcher.match(linear(EventDirection.BOTH)) as MatchResult.Matched
        assertEquals(MatchConfidence.HIGH, r.confidence)
        assertEquals(graph.keys(east, true) + graph.keys(west, true), r.edges)
    }

    @Test
    fun unknownDirectionIsLowConfidence() {
        val r = matcher.match(linear(EventDirection.UNKNOWN)) as MatchResult.Matched
        assertEquals(MatchConfidence.LOW, r.confidence)
    }

    @Test
    fun multipleOsmRefsMatchEitherNumber() {
        val r = matcher.match(linear(EventDirection.ALONG, ref = "E402")) as MatchResult.Matched
        assertEquals(graph.keys(east, true), r.edges)
    }

    @Test
    fun mapShieldsWithTheirNetworkGiveTheRoadNumbers() {
        assertEquals(setOf("A13", "E5"), TrafficMatcher.normaliseRefs("FR:A-road/A 13;e-road/E 05"))
        assertEquals(setOf("N22"), TrafficMatcher.normaliseRefs("FR:N-road/N 22"))
    }

    @Test
    fun followsTheEventRoadRatherThanAShorterStreet() {
        // The A13 bulges north between x = 500 and 1500; a one-way street cuts straight across (Paris, 12/2026).
        val g = FakeRoadGraph()
        val bulge = arrayOf(at(0.0, 0.0), at(500.0, 0.0), at(1000.0, 400.0), at(1500.0, 0.0), at(2000.0, 0.0))
        val a13 = g.road("A 13", true, *bulge)
        g.road("D 103", true, at(500.0, 0.0), at(1500.0, 0.0))
        val location = TrafficLocation(listOf(at(250.0, 3.0), at(1750.0, 3.0)), "A13", EventDirection.ALONG)
        val r = TrafficMatcher(g).match(location) as MatchResult.Matched
        assertEquals(MatchConfidence.HIGH, r.confidence)
        assertEquals(g.keys(a13, true), r.edges)
    }

    @Test
    fun anchorsOnTheRoadBeforeItsSlipRoads() {
        // One-way slip roads of the N22 run nearer the event point than the two-way N22 itself.
        val g = FakeRoadGraph()
        val n22 = g.road("N 22", false, at(0.0, 0.0), at(300.0, 0.0), at(1000.0, 0.0), at(2000.0, 0.0))
        g.road("N 22", true, at(0.0, 6.0), at(100.0, 6.0), at(200.0, 6.0), at(300.0, 0.0), isLink = true)
        val location = TrafficLocation(listOf(at(100.0, 4.0), at(1900.0, 4.0)), "N22", EventDirection.BOTH)
        val r = TrafficMatcher(g).match(location) as MatchResult.Matched
        assertEquals(MatchConfidence.HIGH, r.confidence)
        assertEquals(g.keys(n22, true) + g.keys(n22, false), r.edges)
    }

    @Test
    fun neverFallsBackToAParallelRoad() {
        assertEquals(
            MatchResult.Unmatched(UnmatchedReason.ROAD_REF_MISMATCH),
            matcher.match(linear(EventDirection.ALONG, "N1")),
        )
    }

    @Test
    fun withoutRoadNumberAParallelRoadPreventsHigh() {
        val r = matcher.match(linear(EventDirection.ALONG, ref = null)) as MatchResult.Matched
        assertTrue(r.confidence != MatchConfidence.HIGH)
    }

    @Test
    fun pathLeavingTheRoadIsRejected() {
        // Two N25 stubs joined only through 1 km of D12: the path is mostly on another road.
        val g = FakeRoadGraph()
        g.road("N25", true, at(0.0, 0.0), at(100.0, 0.0))
        g.road("D12", true, at(100.0, 0.0), at(600.0, 300.0), at(1100.0, 0.0))
        g.road("N25", true, at(1100.0, 0.0), at(1200.0, 0.0))
        val location = TrafficLocation(listOf(at(50.0, 0.0), at(1150.0, 0.0)), "N25", EventDirection.ALONG)
        assertEquals(MatchResult.Unmatched(UnmatchedReason.NO_PATH), TrafficMatcher(g).match(location))
    }

    @Test
    fun unnumberedSlipRoadIsAcceptedInsideAPath() {
        val g = FakeRoadGraph()
        val main = g.road("N25", true, at(0.0, 0.0), at(1000.0, 0.0))
        g.road(null, true, at(1000.0, 0.0), at(1050.0, 10.0), isLink = true)
        val after = g.road("N25", true, at(1050.0, 10.0), at(2000.0, 10.0))
        val location = TrafficLocation(listOf(at(100.0, 0.0), at(1900.0, 10.0)), "N25", EventDirection.ALONG)
        val r = TrafficMatcher(g).match(location) as MatchResult.Matched
        assertEquals(MatchConfidence.HIGH, r.confidence)
        assertTrue(r.edges.containsAll(g.keys(main, true) + g.keys(after, true)))
    }

    @Test
    fun eventFarFromTheGraph() {
        val far = TrafficLocation(listOf(at(10_000.0, 10_000.0)), "A16", EventDirection.UNKNOWN)
        assertEquals(MatchResult.Unmatched(UnmatchedReason.NO_ROAD_NEARBY), matcher.match(far))
    }

    @Test
    fun pointEventWithoutHeadingCoversBothCarriagewaysAndIsLow() {
        val point = TrafficLocation(listOf(at(700.0, -12.0)), "A16", EventDirection.UNKNOWN)
        val r = matcher.match(point) as MatchResult.Matched
        assertEquals(MatchConfidence.LOW, r.confidence)
        assertEquals(setOf(east, west), r.edges.map { it.featureId }.toSet())
    }

    @Test
    fun pointEventWithHeadingKeepsItsCarriagewayButNeverHigh() {
        val point = TrafficLocation(listOf(at(700.0, -12.0)), "A16", EventDirection.UNKNOWN, headingDeg = 90.0)
        val r = matcher.match(point) as MatchResult.Matched
        assertEquals(MatchConfidence.MEDIUM, r.confidence)
        assertEquals(setOf(east), r.edges.map { it.featureId }.toSet())
    }

    @Test
    fun pointOnATwoWayRoad() {
        val point = TrafficLocation(listOf(at(700.0, 42.0)), "D940", EventDirection.UNKNOWN)
        val r = matcher.match(point) as MatchResult.Matched
        assertEquals(setOf(true, false), r.edges.map { it.forward }.toSet())
        assertTrue(r.edges.all { it.featureId == d940 })
    }

    @Test
    fun pathSearchesAreBounded() {
        val g = FakeRoadGraph()
        repeat(10) { i -> g.road("A16", true, at(0.0, i * 2.0), at(1000.0, i * 2.0)) }
        TrafficMatcher(g).match(TrafficLocation(listOf(at(100.0, 0.0), at(900.0, 0.0)), "A16", EventDirection.BOTH))
        // At most 3 × 3 searches per direction.
        assertTrue("searches=${g.pathSearches}", g.pathSearches <= 18)
    }

    // --- overlay: freshness, closures, validity, "no data" ------------------------------------------

    @Test
    fun noDataIsNeverFreeFlow() {
        assertSame(EdgeTraffic.NONE, overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(westEdge, t0, 110.0))
        assertEquals(TrafficCondition.NO_DATA, EdgeTraffic.NONE.condition)
    }

    @Test
    fun freshCertainWellMatchedClosureIsConfirmed() {
        val t = overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge, t0 + minute, 110.0)
        assertEquals(TrafficCondition.CLOSED, t.condition)
        assertEquals(ClosureState.CONFIRMED, t.closure)
        assertEquals(minute, t.dataAgeMs)
        assertEquals(setOf(source), t.sources)
    }

    @Test
    fun staleClosureIsOnlyAProposal() {
        val t = overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge, t0 + 40 * minute, 110.0)
        assertEquals(TrafficCondition.STALE, t.condition)
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
    }

    @Test
    fun expiredDataDisappears() {
        assertSame(
            EdgeTraffic.NONE,
            overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge, t0 + 7 * hour, 110.0),
        )
    }

    @Test
    fun blockedPublicationIsStaleEvenIfTheServerAnswers() {
        // Server checked now (304), but the producer has not published for 2 hours.
        val blocked = FeedTimes(publishedAtMs = t0 - 2 * hour, changedAtMs = t0 - 2 * hour, checkedAtMs = t0)
        val t = overlay(event(TrafficEventType.CLOSURE), eventsFeed = blocked).edgeTraffic(eastEdge, t0 + minute, 110.0)
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
        assertEquals(TrafficCondition.STALE, t.condition)
    }

    @Test
    fun publicationTimeLaterThanDownloadIsCapped() {
        assertEquals(t0, FeedTimes(publishedAtMs = t0 + hour, changedAtMs = t0, checkedAtMs = t0).referenceMs)
    }

    @Test
    fun uncertainOrProbableOrPoorlyMatchedClosuresAreNotConfirmed() {
        for (certainty in listOf(EventCertainty.PROBABLE, EventCertainty.UNKNOWN, EventCertainty.RISK_OF)) {
            val t = overlay(event(TrafficEventType.CLOSURE, certainty = certainty)).edgeTraffic(eastEdge, t0, 110.0)
            assertEquals(certainty.name, ClosureState.UNCONFIRMED, t.closure)
        }
        val lowMatch = overlay(
            event(TrafficEventType.CLOSURE, linear(EventDirection.UNKNOWN)),
        ).edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(ClosureState.UNCONFIRMED, lowMatch.closure)
        assertEquals(TrafficCondition.NO_DATA, lowMatch.condition)
        val point = TrafficLocation(listOf(at(300.0, -12.0)), "A16", EventDirection.UNKNOWN, headingDeg = 90.0)
        assertEquals(
            ClosureState.UNCONFIRMED,
            overlay(event(TrafficEventType.CLOSURE, point)).edgeTraffic(eastEdge, t0, 110.0).closure,
        )
    }

    @Test
    fun uninterpretableScheduleNeverConfirms() {
        val day = ValiditySchedule.Uninterpretable("Uniquement de jour")
        val t = overlay(event(TrafficEventType.CLOSURE, schedule = day)).edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
        assertEquals(1, t.events.size)
    }

    @Test
    fun validityIsJudgedAtTheTimeOfPassage() {
        // Night closure 21:00-06:00 Paris time; t0 is 16/12/2026 at 9:00 Paris.
        val night = ValiditySchedule.Recurring(null, 21 * 60, 6 * 60)
        val o = overlay(event(TrafficEventType.CLOSURE, schedule = night))
        assertSame(EdgeTraffic.NONE, o.edgeTraffic(eastEdge, t0, 110.0))
        val passage = Iso8601.parseMillis("2026-12-16T22:00:00+01:00")!!
        val t = o.edgeTraffic(eastEdge, t0, 110.0, passageMs = passage)
        assertEquals(ClosureState.CONFIRMED, t.closure)
    }

    @Test
    fun roadworksAloneSayNothingAboutTheFlow() {
        val t = overlay(event(TrafficEventType.ROADWORKS)).edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(TrafficCondition.NO_DATA, t.condition)
        assertEquals(1, t.events.size)
    }

    @Test
    fun oldQueueInAFreshFileIsNotCurrent() {
        assertEquals(
            TrafficCondition.CONGESTED,
            overlay(event(TrafficEventType.CONGESTION)).edgeTraffic(
                eastEdge,
                t0 + minute,
                110.0,
            ).condition,
        )
        val old = overlay(
            event(TrafficEventType.CONGESTION, observedMs = t0 - hour),
        ).edgeTraffic(eastEdge, t0 + minute, 110.0)
        assertEquals(TrafficCondition.NO_DATA, old.condition)
    }

    @Test
    fun clockJumpingBackIsNotFresh() {
        assertEquals(
            ClosureState.UNCONFIRMED,
            overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(
                eastEdge,
                t0 - 30 * minute,
                110.0,
            ).closure,
        )
    }

    @Test
    fun trafficIsDroppedAfterAMapUpdate() {
        assertSame(
            EdgeTraffic.NONE,
            overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge.copy(mwmVersion = 2), t0, 110.0),
        )
    }

    @Test
    fun measuredSpeedsAndTheirAge() {
        val site = mapOf("S1" to linear(EventDirection.ALONG))
        val o = overlay(speeds = listOf(SpeedObservation("S1", 40.0, 2000, t0, null, source)), sites = site)
        val fresh = o.edgeTraffic(eastEdge, t0 + minute, 110.0)
        assertEquals(TrafficCondition.CONGESTED, fresh.condition)
        assertEquals(40.0, fresh.observedSpeedKmh!!, 0.0)
        assertSame(EdgeTraffic.NONE, o.edgeTraffic(westEdge, t0, 110.0))

        val old = o.edgeTraffic(eastEdge, t0 + 20 * minute, 110.0)
        assertEquals(TrafficCondition.STALE, old.condition)
        assertNull(old.observedSpeedKmh)
        assertSame(EdgeTraffic.NONE, o.edgeTraffic(eastEdge, t0 + 31 * minute, 110.0))
    }

    @Test
    fun stationWithoutDirectionIsIgnored() {
        val site = mapOf("S2" to TrafficLocation(listOf(at(700.0, 0.0)), "A16", EventDirection.UNKNOWN))
        val o = overlay(speeds = listOf(SpeedObservation("S2", 30.0, null, t0, null, source)), sites = site)
        assertSame(EdgeTraffic.NONE, o.edgeTraffic(eastEdge, t0, 110.0))
    }

    @Test
    fun movingTrafficContradictsAClosure() {
        val site = mapOf("S1" to linear(EventDirection.ALONG))
        val speed = SpeedObservation("S1", 95.0, 1500, t0, null, source)
        val t = overlay(event(TrafficEventType.CLOSURE), speeds = listOf(speed), sites = site).edgeTraffic(
            eastEdge,
            t0 + minute,
            110.0,
        )
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
        assertTrue(t.conflicting)
        assertEquals(TrafficCondition.FREE_FLOW, t.condition)
    }

    @Test
    fun twoProvidersNewestOfSameConfidenceWinsAndConflictIsFlagged() {
        val other = TrafficSource("other", "Other", "test")
        val a = SpeedObservation("S1", 100.0, null, t0 - 2 * minute, null, source)
        val b = SpeedObservation("S9", 30.0, null, t0, null, other)
        val o = TrafficOverlay.build(
            listOf(
                TrafficSnapshot(source, feed, feed, speeds = listOf(a)),
                TrafficSnapshot(other, feed, feed, speeds = listOf(b)),
            ),
            mapOf(
                "test" to mapOf("S1" to linear(EventDirection.ALONG)),
                "other" to mapOf("S9" to linear(EventDirection.ALONG)),
            ),
            matcher,
        )
        val t = o.edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(30.0, t.observedSpeedKmh!!, 0.0)
        assertTrue(t.conflicting)
        assertEquals(setOf(source, other), t.sources)
    }

    @Test
    fun holderGivesAStableInstanceToACalculation() {
        val holder = TrafficOverlayHolder()
        val first = overlay(event(TrafficEventType.CLOSURE))
        holder.publish(first)
        val usedByCalculation = holder.current
        holder.publish(TrafficOverlay.EMPTY)
        assertSame(first, usedByCalculation)
        assertEquals(ClosureState.CONFIRMED, usedByCalculation.edgeTraffic(eastEdge, t0, 110.0).closure)
    }

    @Test
    fun matchStatsAreReported() {
        val o =
            overlay(
                event(TrafficEventType.CLOSURE),
                event(TrafficEventType.ACCIDENT, linear(EventDirection.ALONG, "N1")),
            )
        assertEquals(1, o.stats.matched)
        assertEquals(mapOf(UnmatchedReason.ROAD_REF_MISMATCH to 1), o.stats.unmatched)
    }

    @Test
    fun speedClasses() {
        assertEquals(TrafficCondition.FREE_FLOW, TrafficOverlay.classify(100.0, 110.0))
        assertEquals(TrafficCondition.SLOW, TrafficOverlay.classify(60.0, 110.0))
        assertEquals(TrafficCondition.CONGESTED, TrafficOverlay.classify(20.0, 110.0))
    }

    // --- provider, cache, offline -------------------------------------------------------------------

    private class FakeHttp : HttpFetcher {
        var offline = false
        var notModified = false
        var override: HttpResponse? = null
        val etags = ArrayList<String?>()
        val urls = ArrayList<String>()

        override fun get(url: String, etag: String?, maxBytes: Int): HttpResponse {
            if (offline) throw IOException("offline")
            etags += etag
            urls += url
            override?.let { return it }
            if (notModified && etag != null) return HttpResponse(HttpResponse.NOT_MODIFIED, null, etag)
            val name = when {
                url.endsWith("content.xml") -> "datex2_situations_sample.xml"
                url.endsWith("qtvDir.xml") -> "datex2_speeds_sample.xml"
                else -> "dir_sites_sample.csv"
            }
            val bytes = checkNotNull(javaClass.classLoader?.getResourceAsStream(name)).use { it.readBytes() }
            return HttpResponse(HttpResponse.OK, bytes, "\"$name\"")
        }
    }

    private val provider = BisonFuteDirProvider()

    @Test
    fun revalidationDoesNotRejuvenateAnOldPublication() {
        val store = InMemoryTrafficStore()
        val http = FakeHttp()
        val first = provider.refresh(http, store, t0)
        assertEquals(RefreshStatus.UPDATED, first.status)
        assertEquals(5, first.snapshot!!.events.size)
        assertEquals(setOf("MB631.B8"), first.speedLocations.keys)
        // DIR Nord / Nord-Ouest stations have no coordinates: their speeds cannot be placed.
        assertTrue(first.snapshot!!.speeds.all { it.location == null })
        assertEquals(Iso8601.parseMillis("2026-12-16T09:24:33.887+01:00"), first.snapshot!!.eventsFeed!!.publishedAtMs)

        // 304 two hours later: checked now, but the content and its publication are still old.
        http.notModified = true
        val later = t0 + 2 * hour
        val second = provider.refresh(http, store, later)
        assertEquals(RefreshStatus.UNCHANGED, second.status)
        val times = second.snapshot!!.eventsFeed!!
        assertEquals(later, times.checkedAtMs)
        assertEquals(t0, times.changedAtMs)
        assertEquals(FreshnessPolicy.Age.STALE, FreshnessPolicy().eventsAge(times.referenceMs, later))
        assertTrue(http.etags.contains("\"datex2_situations_sample.xml\""))
    }

    @Test
    fun aSpeedsOnlyProviderNeverAsksForTheEvents() {
        val http = FakeHttp()
        val update = BisonFuteDirProvider(eventsUrl = null).refresh(http, InMemoryTrafficStore(), t0)
        assertTrue(update.snapshot!!.events.isEmpty())
        assertNull(update.snapshot!!.eventsFeed)
        assertFalse(update.snapshot!!.speeds.isEmpty())
        assertEquals(setOf("MB631.B8"), update.speedLocations.keys)
        assertTrue(http.urls.none { it.endsWith("content.xml") })
    }

    @Test
    fun sameBytesAgainDoNotRejuvenate() {
        val store = InMemoryTrafficStore()
        val http = FakeHttp()
        provider.refresh(http, store, t0)
        val again = provider.refresh(http, store, t0 + hour)
        assertEquals(RefreshStatus.UNCHANGED, again.status)
        assertEquals(t0, again.snapshot!!.eventsFeed!!.changedAtMs)
    }

    @Test
    fun invalidDownloadKeepsTheLastValidCopy() {
        val store = InMemoryTrafficStore()
        val http = FakeHttp()
        provider.refresh(http, store, t0)
        val before = checkNotNull(store.load(BisonFuteDirProvider.ID, BisonFuteDirProvider.FEED_EVENTS))
        val bad = listOf(
            HttpResponse(HttpResponse.OK, "<html>maintenance</html>".toByteArray(), null),
            HttpResponse(HttpResponse.OK, before.bytes.copyOf(1000), null),
            HttpResponse(500, null, null),
            HttpResponse(302, null, null),
        )
        for (response in bad) {
            http.override = response
            val update = provider.refresh(http, store, t0 + minute)
            assertEquals(RefreshStatus.FROM_CACHE, update.status)
            assertEquals(5, update.snapshot!!.events.size)
            assertEquals(t0, update.snapshot!!.eventsFeed!!.changedAtMs)
            assertFalse(update.errors.isEmpty())
            assertEquals(before, store.load(BisonFuteDirProvider.ID, BisonFuteDirProvider.FEED_EVENTS))
        }
    }

    @Test
    fun offlineUsesTheStoredCopyWithItsRealAge() {
        val store = InMemoryTrafficStore()
        val http = FakeHttp()
        provider.refresh(http, store, t0)
        http.offline = true
        val update = provider.refresh(http, store, t0 + 55 * minute)
        assertEquals(RefreshStatus.FROM_CACHE, update.status)
        assertEquals(t0, update.snapshot!!.eventsFeed!!.changedAtMs)
    }

    @Test
    fun offlineWithoutCacheIsUnavailable() {
        val update = provider.refresh(FakeHttp().apply { offline = true }, InMemoryTrafficStore(), t0)
        assertEquals(RefreshStatus.UNAVAILABLE, update.status)
        assertNull(update.snapshot)
        assertFalse(update.errors.isEmpty())
    }

    @Test
    fun fileStoreRoundTripAndCorruption() {
        val dir = kotlin.io.path.createTempDirectory("traffic").toFile()
        try {
            val store = FileTrafficStore(dir)
            val stored = StoredFeed("bison-fute-dir", "events", t0, t0 + 1, "\"e\"", byteArrayOf(1, 2, 3))
            store.save(stored)
            assertEquals(stored, FileTrafficStore(dir).load("bison-fute-dir", "events"))
            assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
            dir.listFiles()!!.single().writeBytes(byteArrayOf(0, 0))
            assertNull(store.load("bison-fute-dir", "events"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // --- route summary: "no traffic" vs "no data" --------------------------------------------------

    @Test
    fun routeSummaryKeepsUnknownRoadApartFromFreeFlow() {
        val site = mapOf("S1" to linear(EventDirection.ALONG))
        val o = overlay(speeds = listOf(SpeedObservation("S1", 105.0, null, t0, null, source)), sites = site)
        val measured = graph.keys(east, true).map { RouteEdge(it, 500.0, 110.0, t0) }
        val unknown = graph.keys(d940, true).map { RouteEdge(it, 1000.0, 80.0, t0) }

        val summary = RouteTrafficSummary.of(o, measured + unknown, t0 + minute)
        assertTrue(summary.freeFlowM > 0.0)
        assertEquals(summary.totalM, summary.freeFlowM + summary.unknownM, 1e-9)
        assertEquals(summary.freeFlowM / summary.totalM, summary.coverage, 1e-9)

        val onlyUnknown = RouteTrafficSummary.of(o, unknown, t0 + minute)
        assertEquals(0.0, onlyUnknown.freeFlowM, 0.0)
        assertEquals(0.0, onlyUnknown.coverage, 0.0)
        assertTrue(onlyUnknown.isMostlyUnknown)
        assertNull(onlyUnknown.oldestDataAgeMs)

        val later = RouteTrafficSummary.of(o, measured, t0 + 20 * minute)
        assertEquals(later.totalM, later.unknownM, 1e-9)
    }
}
