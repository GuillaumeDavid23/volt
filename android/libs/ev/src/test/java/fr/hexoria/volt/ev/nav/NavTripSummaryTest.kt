package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.charge.ArrivalNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavTripSummaryTest {
    private val h = 3600L
    private val min = 60L

    /** Field report (Royan): plan 9 h 42 with 2 h 17 of charging, navigation showed 7 h 24 and 00:08. */
    @Test
    fun royanDestinationArrivalIncludesCharging() {
        val now = 16 * h * 1000 + 43 * min * 1000 // 16:43
        val stops = listOf(
            StopAhead("Ionity Poitiers", 180.0, 14.0, 45 * min),
            StopAhead("Fastned Niort", 350.0, 12.0, 52 * min),
            StopAhead("Tesla Saintes", 520.0, 15.0, 40 * min),
        )
        val s = NavTripSummary.compute(now, 7 * h + 25 * min, 612.0, stops)
        assertEquals(2 * h + 17 * min, s.times.chargeSeconds)
        assertEquals(9 * h + 42 * min, s.times.totalSeconds)
        // 16:43 + 9 h 42 = 02:25 the next day.
        assertEquals((26 * h + 25 * min) * 1000, s.times.arrivalMs)
        assertEquals(3, s.stopsAhead)
        assertFalse(s.chargeTimeUnknown)
        val next = s.next!!
        assertEquals("Ionity Poitiers", next.name)
        assertEquals(14.0, next.plannedArrivalSocPercent!!, 0.0)
        // Next stop arrival is not the destination arrival.
        assertTrue(next.arrivalMs!! < s.times.arrivalMs)
        assertEquals((now + (7 * h + 25 * min) * 1000 * 180 / 612).toDouble(), next.arrivalMs!!.toDouble(), 1000.0)
    }

    @Test
    fun aMealOfItsOwnDelaysTheArrivalAndTheChargesAfterIt() {
        val stop = StopAhead("Lidl", 100.0, 20.0, 1200)
        val trip = NavTripSummary.compute(0, 7200, 200.0, listOf(stop))
        val before = trip.eating(2100, 50.0)
        assertEquals(7200L + 1200 + 2100, before.times.totalSeconds)
        assertEquals((7200L + 1200 + 2100) * 1000, before.times.arrivalMs)
        assertEquals((3600L + 2100) * 1000, before.next!!.arrivalMs)
        assertEquals(3600L * 1000, trip.eating(2100, 150.0).next!!.arrivalMs)
        assertEquals(3300L, before.times.chargeSeconds)
        assertTrue(before.eats && before.stopsAhead == 1)
        // A car without any charge.
        val petrol = NavTripSummary.compute(0, 7200, 200.0, emptyList()).eating(2100, 50.0)
        assertEquals(9300L, petrol.times.totalSeconds)
    }

    @Test
    fun noStopIsDrivingOnly() {
        val s = NavTripSummary.compute(0, 600, 10.0, emptyList())
        assertEquals(600L, s.times.totalSeconds)
        assertNull(s.next)
        assertEquals(0, s.stopsAhead)
    }

    @Test
    fun stopWithoutPlannedDurationIsFlagged() {
        val s = NavTripSummary.compute(0, 600, 10.0, listOf(StopAhead("A", 5.0, null, null)))
        assertTrue(s.chargeTimeUnknown)
        assertEquals(600L, s.times.totalSeconds)
        assertNull(s.next!!.chargeSeconds)
    }

    @Test
    fun chargingSessionReplacesTheStopBeingCharged() {
        val stops = listOf(StopAhead("Here", 0.1, 10.0, 40 * min), StopAhead("Later", 200.0, 20.0, 30 * min))
        val s = NavTripSummary.compute(0, 3 * h, 300.0, stops, chargingNowSeconds = 12 * min)
        assertEquals(42 * min, s.times.chargeSeconds)
        assertEquals("Later", s.next!!.name)
        assertEquals(1, s.stopsAhead)
        // The next stop is reached after the current session.
        assertEquals((12 * min + 2 * h) * 1000, s.next!!.arrivalMs)
    }

    @Test
    fun unknownDistanceGivesNoStopArrival() {
        val s = NavTripSummary.compute(0, 600, null, listOf(StopAhead("A", null, 10.0, 60)))
        assertNull(s.next!!.arrivalMs)
        assertNull(s.remainingKm)
    }

    @Test
    fun anArrivalAboveTheLevelNowIsNotShown() {
        val s = NavTripSummary.compute(0, 600, 60.0, listOf(StopAhead("A", 10.0, 29.0, 60)))
        assertNull(s.believable(25.0).next!!.plannedArrivalSocPercent)
        assertEquals("the distance is still told", 10.0, s.believable(25.0).next!!.km!!, 0.0)
        assertEquals("a long way down", s, s.believable(27.0))
        assertEquals("no level", s, s.believable(null))
        val direct = NavTripSummary.compute(0, 600, 60.0, emptyList())
        assertEquals(direct, direct.believable(25.0))
    }

    /** A night run: 38 % now and a stop 1 km away still « at 25 % », the figure of the plan. */
    @Test
    fun theNextStopFollowsTheLevelNow() {
        val s = NavTripSummary.compute(
            0,
            6000,
            140.0,
            listOf(StopAhead("A", 1.0, 25.0, 60), StopAhead("B", 90.0, 20.0, 60)),
        )
        fun shown(live: ArrivalNow?) = s.following(live).next!!.plannedArrivalSocPercent!!
        assertEquals(37.6, shown(ArrivalNow(0, 1.1, 37.6, 37.4, atStop = true)), 0.0)
        assertEquals("cannot reach it", 0.0, shown(ArrivalNow(0, 1.1, -4.0, -6.0, atStop = true)), 0.0)
        assertEquals("nothing known", 25.0, shown(null), 0.0)
        assertEquals("another stop", 25.0, shown(ArrivalNow(0, 90.0, 12.0, 8.0, atStop = true)), 0.0)
        assertEquals("the destination", 25.0, shown(ArrivalNow(0, 1.1, 12.0, 8.0)), 0.0)
        val direct = NavTripSummary.compute(0, 600, 60.0, emptyList())
        assertEquals(direct, direct.following(ArrivalNow(0, 60.0, 40.0, 38.0)))
    }

    /** Seen on the emulator: 20 %, 17 %, 20 %, 17 %, as the car went over 2 km between two readings of the level. */
    @Test
    fun theLevelNowIsKeptHoweverFarTheCarWentSince() {
        fun at(vararg stops: StopAhead) = NavTripSummary.compute(0, 6000, 200.0, stops.toList())
        val live = ArrivalNow(0, 60.0, 20.0, 16.0, atStop = true, stopId = "a")
        val a = StopAhead("A", 60.0, 17.0, 60, stopId = "a")
        val b = StopAhead("B", 60.0, 25.0, 60, stopId = "b")
        for (km in listOf(60.0, 57.9, 40.0, 1.0)) {
            assertEquals(20.0, at(a.copy(kmAhead = km), b).following(live).next!!.plannedArrivalSocPercent!!, 0.0)
        }
        assertEquals("another stop, as far", 25.0, at(b).following(live).next!!.plannedArrivalSocPercent!!, 0.0)
    }
}
