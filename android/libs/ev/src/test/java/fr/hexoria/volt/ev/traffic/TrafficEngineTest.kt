package fr.hexoria.volt.ev.traffic

import fr.hexoria.volt.ev.traffic.FakeRoadGraph.Companion.at
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dual-carriageway A16 (one-way eastbound and westbound, 25 m apart) with a parallel two-way D940
 * 40 m to the north: the classic case where a careless matcher puts the event on the wrong road.
 */
class TrafficEngineTest {
    private val graph = FakeRoadGraph()
    private val east = graph.road(
        "A16",
        true,
        at(0.0, 0.0),
        at(500.0, 0.0),
        at(1000.0, 0.0),
        at(1500.0, 0.0),
        at(2000.0, 0.0),
    )
    private val west = graph.road(
        "A16",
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

    private fun linear(direction: EventDirection, ref: String? = "A16") =
        TrafficLocation(listOf(at(400.0, 5.0), at(1600.0, 5.0)), ref, direction)

    private fun event(
        type: TrafficEventType,
        location: TrafficLocation = linear(EventDirection.ALONG),
        certainty: EventCertainty = EventCertainty.CERTAIN,
    ) = TrafficEvent("e-$type", type, certainty, location, t0 - FreshnessPolicy.HOUR, null, t0, null, source)

    private fun overlay(
        vararg events: TrafficEvent,
        speeds: List<SpeedObservation> = emptyList(),
        sites: Map<String, TrafficLocation> = emptyMap(),
    ) = TrafficOverlay.build(listOf(TrafficSnapshot(source, t0, t0, events.toList(), speeds)), sites, matcher)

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
    fun neverFallsBackToAParallelRoad() {
        val r = matcher.match(linear(EventDirection.ALONG, ref = "N1"))
        assertEquals(MatchResult.Unmatched(UnmatchedReason.ROAD_REF_MISMATCH), r)
    }

    @Test
    fun eventFarFromTheGraph() {
        val far = TrafficLocation(listOf(at(10_000.0, 10_000.0)), "A16", EventDirection.UNKNOWN)
        assertEquals(MatchResult.Unmatched(UnmatchedReason.NO_ROAD_NEARBY), matcher.match(far))
    }

    @Test
    fun pointEventCoversBothDirectionsOfTheNearestRoad() {
        val point = TrafficLocation(listOf(at(700.0, 42.0)), "D940", EventDirection.UNKNOWN)
        val r = matcher.match(point) as MatchResult.Matched
        assertEquals(MatchConfidence.LOW, r.confidence)
        assertEquals(setOf(true, false), r.edges.map { it.forward }.toSet())
        assertTrue(r.edges.all { it.featureId == d940 })
    }

    // --- overlay: freshness, closures, "no data" -----------------------------------------------------

    @Test
    fun noDataIsNeverFreeFlow() {
        val o = overlay(event(TrafficEventType.CLOSURE))
        assertSame(EdgeTraffic.NONE, o.edgeTraffic(westEdge, t0, 110.0))
        assertEquals(TrafficCondition.NO_DATA, EdgeTraffic.NONE.condition)
    }

    @Test
    fun freshCertainClosureIsConfirmed() {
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
        val t = overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge, t0 + 7 * FreshnessPolicy.HOUR, 110.0)
        assertSame(EdgeTraffic.NONE, t)
    }

    @Test
    fun probableOrPoorlyMatchedClosureIsNotConfirmed() {
        val probable = overlay(event(TrafficEventType.CLOSURE, certainty = EventCertainty.PROBABLE))
        assertEquals(ClosureState.UNCONFIRMED, probable.edgeTraffic(eastEdge, t0, 110.0).closure)
        val unknownDirection = overlay(event(TrafficEventType.CLOSURE, linear(EventDirection.UNKNOWN)))
        val t = unknownDirection.edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
        assertEquals(TrafficCondition.NO_DATA, t.condition)
    }

    @Test
    fun roadworksAloneSayNothingAboutTheFlow() {
        val t = overlay(event(TrafficEventType.ROADWORKS)).edgeTraffic(eastEdge, t0, 110.0)
        assertEquals(TrafficCondition.NO_DATA, t.condition)
        assertEquals(1, t.events.size)
    }

    @Test
    fun clockJumpingBackIsNotFresh() {
        val t = overlay(event(TrafficEventType.CLOSURE)).edgeTraffic(eastEdge, t0 - 30 * minute, 110.0)
        assertEquals(ClosureState.UNCONFIRMED, t.closure)
    }

    @Test
    fun measuredSpeedsAndTheirAge() {
        val site = mapOf("S1" to linear(EventDirection.ALONG))
        val speed = SpeedObservation("S1", 40.0, 2000, t0, null, source)
        val o = overlay(speeds = listOf(speed), sites = site)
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
    fun speedClasses() {
        assertEquals(TrafficCondition.FREE_FLOW, TrafficOverlay.classify(100.0, 110.0))
        assertEquals(TrafficCondition.SLOW, TrafficOverlay.classify(60.0, 110.0))
        assertEquals(TrafficCondition.CONGESTED, TrafficOverlay.classify(20.0, 110.0))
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

    // --- provider, cache, offline ---------------------------------------------------------------------

    private class FakeHttp(var offline: Boolean = false) : HttpFetcher {
        val etags = ArrayList<String?>()
        var notModified = false

        override fun get(url: String, etag: String?): HttpResponse {
            if (offline) throw IOException("offline")
            etags += etag
            if (notModified && etag != null) return HttpResponse(HttpResponse.NOT_MODIFIED, null, etag)
            val name = when {
                url.endsWith("content.xml") -> "datex2_situations_sample.xml"
                url.endsWith("qtvDir.xml") -> "datex2_speeds_sample.xml"
                else -> "dir_sites_sample.csv"
            }
            val bytes = checkNotNull(javaClass.classLoader?.getResourceAsStream(name)).readBytes()
            return HttpResponse(HttpResponse.OK, bytes, "\"$name\"")
        }
    }

    @Test
    fun providerUpdatesThenRevalidatesThenFallsBackToCache() {
        val provider = BisonFuteDirProvider()
        val store = InMemoryTrafficStore()
        val http = FakeHttp()

        val first = provider.refresh(http, store, t0)
        assertEquals(RefreshStatus.UPDATED, first.status)
        assertEquals(5, first.snapshot!!.events.size)
        assertEquals(setOf("MB631.B8"), first.speedLocations.keys)
        // DIR Nord / Nord-Ouest stations have no coordinates: their speeds cannot be placed.
        assertTrue(first.snapshot!!.speeds.all { it.location == null })

        http.notModified = true
        val second = provider.refresh(http, store, t0 + 5 * minute)
        assertEquals(RefreshStatus.NOT_MODIFIED, second.status)
        assertEquals(t0 + 5 * minute, second.snapshot!!.fetchedAtMs)
        assertTrue(http.etags.contains("\"datex2_situations_sample.xml\""))

        http.offline = true
        val third = provider.refresh(http, store, t0 + 60 * minute)
        assertEquals(RefreshStatus.FROM_CACHE, third.status)
        // The cached copy keeps its real age: 55 minutes, stale for events.
        assertEquals(t0 + 5 * minute, third.snapshot!!.fetchedAtMs)
        val cache = TrafficCache()
        cache.put(third.snapshot!!)
        assertEquals(FreshnessPolicy.Age.STALE, cache.eventsAge(BisonFuteDirProvider.ID, t0 + 60 * minute))
    }

    @Test
    fun offlineWithoutCacheIsUnavailable() {
        val update = BisonFuteDirProvider().refresh(FakeHttp(offline = true), InMemoryTrafficStore(), t0)
        assertEquals(RefreshStatus.UNAVAILABLE, update.status)
        assertNull(update.snapshot)
    }

    @Test
    fun cacheIgnoresALateOlderDownload() {
        val cache = TrafficCache()
        cache.put(TrafficSnapshot(source, t0 + minute, null))
        cache.put(TrafficSnapshot(source, t0, null))
        assertEquals(t0 + minute, cache.snapshots().single().fetchedAtMs)
    }
}
