package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Restore after a process death (system kill in the background, crash, phone restart), case by case. The guidance
 * is never started at launch; « Reprendre » restarts it only when it was running at the kill. The driver's stops,
 * replaced and excluded chargers and the trip's vehicle come back.
 */
class TripResumeLifecycleTest {
    private val t0 = 1_700_000_000_000L
    private val later = t0 + 20 * 60_000L
    private val nearLastLat = 48.01
    private val nearLastLon = 0.21

    /** As VoltTripResume saves it every minute while guiding. */
    private val guiding = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(45.624, -1.029, "Royan"),
        stops = listOf(
            SavedStop(49.36, 1.01, "⚡ Lidl", chargeId = "FRLDL", passed = true),
            SavedStop(47.39, 0.68, "Chez Paul"),
            SavedStop(46.58, 0.34, "⚡ Maze", chargeId = "IZIVIA-MAZE"),
        ),
        vehicleId = "e208",
        routing = "car",
        lastLat = 48.0,
        lastLon = 0.2,
        socPercent = 41.0,
        socOrigin = DataOrigin.MEASURED,
        socTimeMs = t0,
        remainingKm = 380.0,
        remainingS = 14_000.0,
        lastActivityMs = t0,
        pinnedIds = listOf("IZIVIA-MAZE"),
        excludedIds = listOf("IONITY-LONGUE"),
    )

    private fun start(s: TripSnapshot?, saved: Boolean = true, now: Long = later, running: Boolean = false) =
        ResumeStartup.decide(s, saved, now, running, nearLastLat to nearLastLon)

    /** What survives the kill: only what was written to disk. */
    private fun afterKill(s: TripSnapshot) = TripSnapshot.parse(s.toJson())!!

    @Test
    fun killedDuringPreparationShowsThePlannedRouteNeverGuides() {
        // Nothing saved by VoltNav (it saves once guiding); Organic Maps kept the planned route.
        assertEquals(StartupAction.RestorePlanning(null), start(null))
        // Nothing planned yet either.
        assertEquals(StartupAction.Nothing, start(null, saved = false))
    }

    @Test
    fun anOlderTripIsReplacedByANewDestination() {
        // Planning Lille after an interrupted Royan trip: the Royan card must not come back over the Lille route.
        assertTrue(guiding.supersededBy(50.63, 3.06))
        // The same destination (a resume, a recalculation) keeps it.
        assertFalse(guiding.supersededBy(guiding.destination.lat + 0.0001, guiding.destination.lon))
        // An address 250 m away is another trip.
        assertTrue(guiding.supersededBy(guiding.destination.lat + 0.00225, guiding.destination.lon))
        assertFalse(guiding.copy(status = TripSnapshot.Status.FINISHED).supersededBy(50.63, 3.06))
        // A kept route too (campaign 4: a kept snapshot must not come back over another destination).
        assertTrue(guiding.copy(status = TripSnapshot.Status.CANCELLED).supersededBy(50.63, 3.06))
    }

    @Test
    fun killedWhileGuidingOffersAndResumesTheGuidance() {
        val saved = afterKill(guiding)
        assertEquals(StartupAction.Offer(saved), start(saved))
        val plan = ResumePlan.of(saved, garageIds = listOf("e208", "kona"), selectedId = "e208")
        assertNull(plan.selectVehicleId)
        // The passed stop stays behind; the driver's own stop is the router's, VoltNav's comes back as VoltNav's.
        assertEquals(listOf(Triple(46.58, 0.34, "IZIVIA-MAZE")), plan.chargeStops)
        assertEquals(listOf("IZIVIA-MAZE"), plan.pinnedIds)
        assertEquals(listOf("IONITY-LONGUE"), plan.excludedIds)
        assertEquals(listOf("Chez Paul", "⚡ Maze"), saved.stopsLeft.map { it.title })
    }

    @Test
    fun theProcessSurvivedShowsTheRunningGuidance() {
        assertEquals(StartupAction.ShowRunning, start(guiding, running = true))
    }

    @Test
    fun killedDuringAChargingStopNeverStartsTheGuidanceByItself() {
        // VoltTripResume.onCharging(true): the charging screen opened a session.
        val charging = afterKill(
            guiding.copy(status = TripSnapshot.Status.CHARGING, charging = true, guiding = false),
        )
        // Even after a night at the charger.
        val nextMorning = t0 + 30 * 3_600_000L
        assertEquals(StartupAction.Offer(charging), start(charging, now = nextMorning))
        val plan = ResumePlan.of(charging, listOf("e208"), "e208")
        assertEquals(listOf("IZIVIA-MAZE"), plan.pinnedIds)
        assertEquals(listOf("IONITY-LONGUE"), plan.excludedIds)
    }

    @Test
    fun guidanceStoppedNearAChargerIsAPauseNotAGuidance() {
        val paused = afterKill(guiding.copy(guiding = false))
        assertEquals(StartupAction.Offer(paused), start(paused))
    }

    @Test
    fun afterArrivalNothingComesBack() {
        val done = afterKill(guiding.copy(status = TripSnapshot.Status.FINISHED, guiding = false))
        assertEquals(StartupAction.Forget(ResumeDecision.Reason.FINISHED), start(done))
        // At the destination with a trip still marked driving (killed in the last metres).
        assertEquals(
            StartupAction.Forget(ResumeDecision.Reason.ARRIVED),
            ResumeStartup.decide(guiding, true, later, false, 45.6245 to -1.0295),
        )
    }

    @Test
    fun afterCancelNoCardAndTheKeptRouteStaysAPlan() {
        val cancelled = afterKill(guiding.copy(status = TripSnapshot.Status.CANCELLED, guiding = false))
        // « Arrêter et conserver »: the route is shown in planning, never guided.
        assertEquals(StartupAction.RestorePlanning(cancelled), start(cancelled))
        // Organic Maps' points gone (consumed by a restore, campaign 5 N1): the kept trip comes back from its
        // snapshot. Closing the planning deletes the snapshot itself, so a kept snapshot is always a live trip.
        assertEquals(StartupAction.RestorePlanning(cancelled), start(cancelled, saved = false))
    }

    @Test
    fun aKeptRouteSurvivesAKillDuringItsRebuild() {
        fun keep(kept: Boolean, navigating: Boolean, planning: Boolean, built: Boolean) =
            KeptRoute.keepSavedPoints(kept, navigating, planning, built)
        // Campaign 3: « Stop and keep the route », Home, then a system kill while the route was being rebuilt in
        // planning. The points saved at the keep must stay on disk...
        assertTrue(keep(kept = true, navigating = false, planning = true, built = false))
        // ...so the next start shows the kept route in planning, without a card and without guidance.
        val cancelled = afterKill(guiding.copy(status = TripSnapshot.Status.CANCELLED, guiding = false))
        assertEquals(StartupAction.RestorePlanning(cancelled), start(cancelled, saved = true))
        // Once rebuilt (or guided again, or without a keep), Organic Maps' own rule applies: built routes are saved,
        // an unbuilt planning saves nothing.
        assertFalse(keep(kept = true, navigating = false, planning = true, built = true))
        assertFalse(keep(kept = true, navigating = true, planning = false, built = true))
        assertFalse(keep(kept = false, navigating = false, planning = true, built = false))
        // A cancel left no planning: nothing to keep.
        assertFalse(keep(kept = true, navigating = false, planning = false, built = false))
    }

    @Test
    fun anExpiredTripIsForgotten() {
        assertEquals(
            StartupAction.Forget(ResumeDecision.Reason.EXPIRED),
            start(guiding, now = t0 + 25 * 3_600_000L),
        )
    }

    @Test
    fun theTripsVehicleComesBack() {
        // The driver switched vehicle after the kill: the trip's one is selected again.
        assertEquals("e208", ResumePlan.of(guiding, listOf("e208", "kona"), "kona").selectVehicleId)
        // Deleted from the garage since: the current one stays.
        assertNull(ResumePlan.of(guiding, listOf("kona"), "kona").selectVehicleId)
        assertNull(ResumePlan.of(guiding.copy(vehicleId = null), listOf("kona"), "kona").selectVehicleId)
    }

    @Test
    fun olderFilesReadTheGuidanceFromTheirStatus() {
        val v2 = guiding.toJson().substringBefore(",\"guiding\"") + "}"
        assertTrue(TripSnapshot.parse(v2)!!.guiding)
        val v2Charging = guiding.copy(status = TripSnapshot.Status.CHARGING, charging = true)
            .toJson().substringBefore(",\"guiding\"") + "}"
        assertFalse(TripSnapshot.parse(v2Charging)!!.guiding)
        assertEquals(guiding.copy(guiding = false), TripSnapshot.parse(guiding.copy(guiding = false).toJson()))
    }
}
