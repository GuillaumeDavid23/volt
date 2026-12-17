package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(ResumeDecision.Reason.MOVED_AWAY, reason(ResumePolicy.decide(snap, now, false, 50.258, 2.019)))
        // Far from the last position but much closer to Royan: still the same journey.
        assertEquals(ResumeDecision.Offer(snap), ResumePolicy.decide(snap, now, false, 46.0, -0.8))
    }
}
