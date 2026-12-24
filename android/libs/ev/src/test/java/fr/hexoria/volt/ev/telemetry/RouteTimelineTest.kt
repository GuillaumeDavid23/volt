package fr.hexoria.volt.ev.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTimelineTest {
    private var now = 1_000L
    private val sent = mutableListOf<Map<String, Any?>>()
    private val timeline = RouteTimeline({ now }, { sent += it })

    @Test
    fun aRequestThroughItsChargersGivesTheFourDelays() {
        timeline.buildStarted()
        now += 900
        timeline.routeBuilt(97.26)
        now += 300
        timeline.planReady(stopCount = 1, checked = false)
        now += 100
        timeline.variantsReady(2)
        assertTrue("waits for the plan checked on its route", sent.isEmpty())
        timeline.internalRebuild()
        timeline.buildStarted()
        now += 700
        timeline.routeBuilt(99.0)
        now += 50
        timeline.planReady(stopCount = 1, checked = true)

        val r = sent.single()
        assertEquals(RouteTimeline.READY, r["outcome"])
        assertEquals(true, r["cold"])
        assertEquals(900L, r["route_ms"])
        assertEquals(2050L, r["plan_ms"])
        assertEquals(true, r["plan_verified"])
        assertEquals(1300L, r["variants_ms"])
        assertEquals(2, r["variants"])
        assertEquals(2, r["builds"])
        assertEquals(97.3, r["route_km"])
        assertFalse(timeline.open)
    }

    @Test
    fun aNewRequestEndsTheOldOneAndIsWarm() {
        timeline.buildStarted()
        now += 500
        timeline.routeBuilt(10.0)
        timeline.buildStarted()
        assertEquals(RouteTimeline.SUPERSEDED, sent.single()["outcome"])
        assertEquals(500L, sent.single()["route_ms"])
        now += 200
        timeline.routeBuilt(10.0)
        timeline.planReady(0, checked = true)
        timeline.variantsReady(0)
        assertEquals(RouteTimeline.READY, sent[1]["outcome"])
        assertEquals(false, sent[1]["cold"])
        assertEquals(200L, sent[1]["route_ms"])
    }

    @Test
    fun failureAndStartBeforeTheEndAreRecorded() {
        timeline.buildStarted()
        timeline.failed()
        assertEquals(RouteTimeline.FAILED, sent.single()["outcome"])
        assertEquals(null, sent.single()["route_ms"])
        timeline.buildStarted()
        timeline.routeBuilt(5.0)
        timeline.navigationStarted()
        assertEquals(RouteTimeline.NAVIGATING, sent[1]["outcome"])
    }

    @Test
    fun rebuildsDuringTheDriveAreNotRequests() {
        timeline.routeBuilt(5.0)
        timeline.planReady(0, checked = true)
        timeline.variantsReady(0)
        timeline.failed()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun anAnnouncedRebuildWithoutARequestOpenIsIgnored() {
        timeline.internalRebuild()
        timeline.buildStarted()
        assertTrue("a request opens", timeline.open)
    }
}
