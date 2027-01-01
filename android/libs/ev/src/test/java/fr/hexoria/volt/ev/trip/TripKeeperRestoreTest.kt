package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The saved route points may be there and still give nothing back: the snapshot is the source of truth. */
class TripKeeperRestoreTest {
    private val trip = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(47.32, 5.04, "Dijon"),
        stops = emptyList(),
        vehicleId = null,
        routing = "car",
        lastLat = null,
        lastLon = null,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = null,
        remainingS = null,
        lastActivityMs = 1_000,
        guiding = true,
        tripId = "trip-dijon",
    )
    private var json: String? = trip.toJson()
    private var restored: RestoredRoute? = null
    private var hasFile = true
    private val rebuilt = mutableListOf<TripSnapshot>()
    private val keeper = TripKeeper(
        object : SnapshotStore {
            override fun read() = json

            override fun write(json: String) {
                this@TripKeeperRestoreTest.json = json
            }

            override fun clear() {
                json = null
            }
        },
        object : SavedRoutePoints {
            override fun hasSaved() = hasFile

            override fun saveNow() = Unit

            override fun saveAsOrganicMaps() = Unit

            override fun restore() = restored

            override fun delete() = Unit
        },
    )

    private fun resume() = keeper.resume(trip, 2_000) { rebuilt += it }

    @Test
    fun theSavedPointsOfTheTripAreEnough() {
        restored = RestoredRoute(47.32 to 5.04)
        resume()
        assertTrue(rebuilt.isEmpty())
    }

    @Test
    fun anUnreadableFileIsReplacedByTheSnapshot() {
        resume()
        assertEquals(listOf(trip), rebuilt)
        assertTrue(keeper.tripRoute)
        assertNotNull(keeper.snapshot())
    }

    @Test
    fun anotherTripsPointsAreReplacedByTheSnapshot() {
        restored = RestoredRoute(48.85 to 2.35)
        resume()
        assertEquals(listOf(trip), rebuilt)
    }

    @Test
    fun withoutAFileToo() {
        hasFile = false
        resume()
        assertEquals(listOf(trip), rebuilt)
    }

    @Test
    fun aKeptRouteThatCannotBeLoadedComesBackFromTheSnapshot() {
        json = trip.copy(status = TripSnapshot.Status.CANCELLED, guiding = false).toJson()
        val action = keeper.startup(2_000, navigationRunning = false, here = null) { rebuilt += it }
        assertTrue(action is StartupAction.RestorePlanning)
        assertEquals(1, rebuilt.size)
    }

    @Test
    fun atStartTheRouteBeingPlannedLastWinsOverTheKeptTrip() {
        json = trip.copy(status = TripSnapshot.Status.CANCELLED, guiding = false).toJson()
        restored = RestoredRoute(48.85 to 2.35)
        keeper.startup(2_000, navigationRunning = false, here = null) { rebuilt += it }
        assertTrue(rebuilt.isEmpty())
        assertNotNull(keeper.snapshot())
        // Built, it takes the kept trip's place.
        keeper.routeBuilt(RouteState(navigating = false, planning = true, built = true), 48.85 to 2.35, emptyList())
        assertNull(keeper.snapshot())
    }

    private val viaBeaune = SavedStop(47.02, 4.84, "Beaune")
    private val viaDole = SavedStop(47.09, 5.49, "Dole")

    private fun resumeOf(trip: TripSnapshot, route: RestoredRoute): Boolean {
        restored = route
        rebuilt.clear()
        keeper.resume(trip, 2_000) { rebuilt += it }
        return rebuilt.isEmpty()
    }

    private fun via(vararg stops: SavedStop) = RestoredRoute(47.32 to 5.04, stops.map { it.lat to it.lon })

    @Test
    fun anArrival250MetresAwayIsAnotherTrip() {
        assertFalse(resumeOf(trip, RestoredRoute(47.32225 to 5.04)))
    }

    @Test
    fun theSameArrivalThroughOtherStopsIsNotTheTrip() {
        val planned = trip.copy(stops = listOf(viaBeaune, viaDole), guiding = false)
        assertTrue(resumeOf(planned, via(viaBeaune, viaDole)))
        assertFalse("another order", resumeOf(planned, via(viaDole, viaBeaune)))
        assertFalse("one less", resumeOf(planned, via(viaDole)))
        assertFalse("one more", resumeOf(planned.copy(stops = listOf(viaBeaune)), via(viaBeaune, viaDole)))
    }

    @Test
    fun aStopPassedSinceTheLastSaveIsNotComeBackTo() {
        val guided = trip.copy(stops = listOf(viaBeaune, viaDole))
        assertTrue(resumeOf(guided, via(viaDole)))
        assertFalse("the last one is still ahead", resumeOf(guided, via(viaBeaune)))
    }

    @Test
    fun aDeathBetweenTheTwoWritesOfAChangeBringsBackTheTripAsSaved() {
        // Kept trip A; the driver takes its stop off (B): the points are written, the app dies before the trip is.
        val kept = trip.copy(status = TripSnapshot.Status.CANCELLED, guiding = false, stops = listOf(viaBeaune))
        repeat(2) {
            json = kept.toJson()
            restored = via()
            rebuilt.clear()
            keeper.startup(2_000, navigationRunning = false, here = null) { rebuilt += it }
            assertEquals(listOf(viaBeaune), rebuilt.single().stops)
        }
    }

    @Test
    fun aRouteBuiltThroughOtherStopsIsWrittenInTheTrip() {
        restored = via()
        resume()
        keeper.routeBuilt(RouteState(navigating = false, planning = true, built = true), 47.32 to 5.04, listOf(viaDole))
        val saved = keeper.snapshot()!!
        assertEquals(listOf(viaDole), saved.stops)
        assertEquals("trip-dijon", saved.tripId)
        assertFalse(saved.guiding)
    }
}
