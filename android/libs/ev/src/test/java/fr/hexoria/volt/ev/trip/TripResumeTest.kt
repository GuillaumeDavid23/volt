package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripResumeTest {
    private val royan = SavedStop(45.624, -1.029, "Royan")
    private val snap = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = royan,
        stops = listOf(
            SavedStop(49.36, 1.01, "⚡ Lidl", chargeId = "FRLDL", passed = true),
            SavedStop(47.39, 0.68, "Chez Paul \"P\""),
            SavedStop(46.58, 0.34, "⚡ Poitiers", chargeId = "FRX"),
        ),
        vehicleId = "car-1",
        routing = "car|toll",
        lastLat = 48.0,
        lastLon = 0.2,
        socPercent = 41.0,
        socOrigin = DataOrigin.ESTIMATED,
        socTimeMs = 1_000,
        remainingKm = 380.0,
        remainingS = 14_000.0,
        lastActivityMs = 10_000_000,
    )

    @Test
    fun `only a guidance cut a moment ago goes on by itself`() {
        val s = snap.copy(guiding = true, charging = false, lastActivityMs = 0)
        assertTrue(ResumePolicy.wasJustGuided(s, 60_000))
        assertFalse(ResumePolicy.wasJustGuided(s, 31 * 60_000))
        assertFalse("clock set back", ResumePolicy.wasJustGuided(s, -1))
        assertFalse(ResumePolicy.wasJustGuided(s.copy(guiding = false), 60_000))
        assertFalse(ResumePolicy.wasJustGuided(s.copy(charging = true), 60_000))
    }

    @Test
    fun roundTrips() {
        val back = TripSnapshot.parse(snap.toJson())
        assertEquals(snap, back)
        assertEquals(1, back!!.chargeStopsLeft)
        assertEquals(listOf("Chez Paul \"P\"", "⚡ Poitiers"), back.stopsLeft.map { it.title })
        assertNull(TripSnapshot.parse("{broken"))
        assertNull(TripSnapshot.parse("{\"status\":\"DRIVING\"}"))
    }

    @Test
    fun offersOnlyWhatStillMakesSense() {
        val now = snap.lastActivityMs + 3_600_000
        assertEquals(ResumeDecision.Offer(snap), ResumePolicy.decide(snap, now, false, 48.01, 0.21))
        assertEquals(ResumeDecision.ShowRunning, ResumePolicy.decide(snap, now, true, null, null))
        fun reason(d: ResumeDecision) = (d as ResumeDecision.Drop).reason
        assertEquals(
            ResumeDecision.Reason.FINISHED,
            reason(ResumePolicy.decide(snap.copy(status = TripSnapshot.Status.FINISHED), now, false, null, null)),
        )
        assertEquals(
            ResumeDecision.Reason.CANCELLED,
            reason(ResumePolicy.decide(snap.copy(status = TripSnapshot.Status.CANCELLED), now, false, null, null)),
        )
        val dayLater = snap.lastActivityMs + 25 * 3_600_000L
        assertEquals(ResumeDecision.Reason.EXPIRED, reason(ResumePolicy.decide(snap, dayLater, false, null, null)))
        // A night of charging is still the same trip.
        assertEquals(
            ResumeDecision.Offer(snap.copy(charging = true)),
            ResumePolicy.decide(snap.copy(charging = true), dayLater, false, null, null),
        )
        assertEquals(ResumeDecision.Reason.ARRIVED, reason(ResumePolicy.decide(snap, now, false, 45.625, -1.03)))
        // Back home, 230 km from where the trip stopped and farther from Royan: another day, another trip.
        assertEquals(ResumeDecision.Reason.MOVED_AWAY, reason(ResumePolicy.decide(snap, now, false, 50.250, 2.040)))
        // Far from the last position but much closer to Royan: still the same journey.
        assertEquals(ResumeDecision.Offer(snap), ResumePolicy.decide(snap, now, false, 46.0, -0.8))
    }

    @Test
    fun theDriversChoicesSurviveAResume() {
        val chosen = snap.copy(pinnedIds = listOf("IZIVIA-MAZE"), excludedIds = listOf("IONITY-LONGUE"))
        assertEquals(chosen, TripSnapshot.parse(chosen.toJson()))
        // A version 1 file has none.
        val v1 = snap.toJson().substringBefore(",\"pinned\"") + "}"
        assertEquals(emptyList<String>(), TripSnapshot.parse(v1)!!.pinnedIds)
    }

    @Test
    fun theStopsLeftAreCheckedNotPlannedAgain() {
        fun along(id: String, km: Double) = fr.hexoria.volt.ev.StationOnRoute(
            fr.hexoria.volt.ev.ChargingStation(
                id,
                id,
                0.0,
                0.0,
                150.0,
                setOf(fr.hexoria.volt.ev.Connector.CCS),
                source = "t",
            ),
            km,
            0.3,
        )
        val trip = snap.copy(
            stops = snap.stops + SavedStop(46.0, -0.6, "⚡ Saintes", chargeId = "FRS"),
        )
        // The passed stop (FRLDL) is not looked for; the others come back in route order.
        val plan = ResumedStops.plan(trip, listOf(along("FRS", 250.0), along("FRX", 120.0), along("OTHER", 30.0)), 9e3)
        assertEquals(listOf("FRX", "FRS"), plan!!.stops.map { it.stationOnRoute.station.id })
        assertTrue(plan.feasible)
        // A charger no longer on the route: planned again.
        assertNull(ResumedStops.plan(trip, listOf(along("FRX", 120.0)), 9e3))
        // No VoltNav stop left: nothing to check.
        assertNull(ResumedStops.plan(snap.copy(stops = emptyList()), emptyList(), 9e3))
    }
}
