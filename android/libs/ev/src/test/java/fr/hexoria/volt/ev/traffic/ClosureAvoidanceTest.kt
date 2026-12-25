package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosureAvoidanceTest {
    private val now = 1_800_000_000L
    private val validUntil = now + 1200

    // Two carriageways of a motorway running west-east, 30 m apart, cut in 100 m pieces at lon steps of 0.00137.
    private fun carriageway(featureId: Int, lat: Double, westward: Boolean, mwm: String = "France_A") = RoadPolyline(
        mwm,
        261223,
        featureId,
        setOf("A13"),
        oneway = true,
        isLink = false,
        points = (0..10).map { GeoPoint(lat, 2.0 + 0.00137 * it) }.let { if (westward) it.reversed() else it },
    )

    private val westbound = carriageway(1, 48.80000, westward = true)
    private val eastbound = carriageway(2, 48.80027, westward = false)

    private fun closure(
        points: List<GeoPoint> = listOf(GeoPoint(48.80000, 2.0124), GeoPoint(48.80000, 2.0013)),
        direction: String = "westBound",
        startS: Long? = now - 3600,
        endS: Long? = now + 3600,
        observedS: Long? = now - 60,
    ) = RoadEvent(
        "bf:1", 1, "bf-b", "DIR Île-de-France", "closure", "roadClosed", true, RoadEvent.Certainty.CERTAIN,
        RoadEvent.Status.ACTIVE, startS, endS, "high", "A0013", direction, null, points, observedS, "",
    )

    @Test
    fun readsTheRoadLinesOfTheEngine() {
        val road = RoadPolyline.parse("France_A\t261223\t42\tFR:A-road/A 13;e-road/E 05\t1\t0\t48.8,2.0;48.81,2.01")
        assertEquals(setOf("A13", "E5"), road?.refs)
        assertEquals(42, road?.featureId)
        assertTrue(road!!.oneway)
        assertNull(RoadPolyline.parse("France_A\t261223\t42\t\t1\t0\t48.8,2.0"))
        assertNull(RoadPolyline.parse("France_A\tx\t42\t\t1\t0\t48.8,2.0;48.81,2.01"))
        assertNull(RoadPolyline.parse("France_A\t261223\t42"))
    }

    @Test
    fun directionComesFromTheOrderOfThePointsAndMustAgreeWithTheCompass() {
        assertEquals(EventDirection.ALONG, ClosureAvoidance.location(closure())?.direction)
        assertEquals(EventDirection.UNKNOWN, ClosureAvoidance.location(closure(direction = "eastBound"))?.direction)
        assertEquals(EventDirection.BOTH, ClosureAvoidance.location(closure(direction = "bothWays"))?.direction)
        assertEquals("A13", ClosureAvoidance.location(closure())?.roadRef)
    }

    @Test
    fun onlyCertainCurrentRecentClosuresOfAStretch() {
        assertTrue(ClosureAvoidance.isCandidate(closure(), now, validUntil))
        assertFalse(ClosureAvoidance.isCandidate(closure().copy(closed = false), now, validUntil))
        assertFalse(
            ClosureAvoidance.isCandidate(closure().copy(certainty = RoadEvent.Certainty.PROBABLE), now, validUntil),
        )
        assertFalse(ClosureAvoidance.isCandidate(closure(points = listOf(GeoPoint(48.8, 2.01))), now, validUntil))
        assertFalse("planned", ClosureAvoidance.isCandidate(closure(startS = now + 60), now, validUntil))
        assertFalse("ended", ClosureAvoidance.isCandidate(closure(endS = now - 1), now, validUntil))
        assertFalse("file too old", ClosureAvoidance.isCandidate(closure(), validUntil + 1, validUntil))
        val silent = closure(endS = null, observedS = now - ClosureAvoidance.MAX_SILENCE_S - 1)
        assertFalse("no end, no news for months", ClosureAvoidance.isCandidate(silent, now, validUntil))
        assertTrue(ClosureAvoidance.isCandidate(closure(endS = null), now, validUntil))
    }

    @Test
    fun closesOnlyTheCarriagewayOfTheEventAndItsCopyInTheNextMap() {
        val copy = carriageway(7, 48.80000, westward = true, mwm = "France_B")
        val segments = ClosureAvoidance.closedSegments(listOf(closure()), now, validUntil) { _, _ ->
            listOf(westbound, eastbound, copy)
        }
        assertTrue(segments.isNotEmpty())
        assertTrue(segments.all { it.eventId == "bf:1" && it.road == "A13" && it.edge.forward })
        assertEquals(setOf(1, 7), segments.map { it.edge.featureId }.toSet())
        assertEquals(
            segments.filter { it.edge.featureId == 1 }.map { it.edge.segmentIdx },
            segments.filter { it.edge.featureId == 7 }.map { it.edge.segmentIdx },
        )
    }

    @Test
    fun anUncertainMatchClosesNothing() {
        val unknownWay = closure(direction = "eastBound")
        assertTrue(
            ClosureAvoidance.closedSegments(listOf(unknownWay), now, validUntil) { _, _ ->
                listOf(westbound, eastbound)
            }
                .isEmpty(),
        )
        val noRoad = ClosureAvoidance.closedSegments(listOf(closure()), now, validUntil) { _, _ -> emptyList() }
        assertTrue(noRoad.isEmpty())
    }

    @Test
    fun writesTheFileTheRouterReads() {
        val text = ClosureAvoidance.format(
            now,
            validUntil,
            listOf(ClosedSegment("bf:1", "A13", EdgeKey("France_A", 261223, 1, 4, false))),
        )
        assertEquals(
            "#volt-closures-1\tproduced_s=$now\tvalid_until_s=$validUntil\n" +
                "event_id\troad\tmwm\tversion\tfeature\tsegment\tforward\n" +
                "bf:1\tA13\tFrance_A\t261223\t1\t4\t0\n",
            text,
        )
    }
}
