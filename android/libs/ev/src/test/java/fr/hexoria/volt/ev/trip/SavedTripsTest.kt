package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedTripsTest {
    private val sea = SavedStop(50.10, 1.83, "La \"mer\"", detail = "Plage")
    private val charger = SavedStop(49.90, 2.10, "Aire d'essai", chargeId = "FR*1")
    private val friend = SavedStop(49.95, 2.00, "Chez Léa")
    private val trip = SavedTrip(
        "a", "Week-end", null, sea, listOf(friend, charger), "kona", listOf("Toll"), listOf("FR*1"), listOf("FR*2"),
        123.4, 1000,
    )

    @Test
    fun aTripComesBackWhole() {
        val away = trip.copy(id = "b", start = friend, vehicleId = null, km = null, usedMs = 2000)
        assertEquals(listOf(away, trip), SavedTrips.parse(SavedTrips().put(trip).put(away).toJson()).trips)
    }

    @Test
    fun aDepartureComesBackOnlyWhileItIsAhead() {
        val later = SavedTrips.parse(SavedTrips().put(trip.copy(departureMs = 5000)).toJson()).trips.single()
        assertEquals(5000L, later.departureAt(4999))
        assertNull(later.departureAt(5000))
        assertNull(trip.departureAt(0))
    }

    @Test
    fun brokenFilesAndTripsNeverHideTheOthers() {
        assertTrue(SavedTrips.parse(null).trips.isEmpty())
        assertTrue(SavedTrips.parse("{oops").trips.isEmpty())
        val file = SavedTrips().put(trip).toJson().replace("\"trips\":[", "\"trips\":[{\"id\":\"x\"},7,")
        assertEquals(listOf(trip), SavedTrips.parse(file).trips)
    }

    @Test
    fun theLatestUsedComesFirstAndASavedOneIsReplaced() {
        val old = trip.copy(id = "b", name = "Travail", usedMs = 1)
        val trips = SavedTrips().put(trip).put(old)
        assertEquals(listOf("a", "b"), trips.trips.map { it.id })
        val used = trips.put(old.copy(usedMs = 5000, name = "Bureau"))
        assertEquals(listOf("Bureau", "Week-end"), used.trips.map { it.name })
        assertNull(used.remove("b").trip("b"))
    }

    @Test
    fun theSameRouteIsKnownWhateverItsChargersAndName() {
        val trips = SavedTrips().put(trip)
        assertEquals("a", trips.sameRouteAs(trip.copy(id = "z", name = "", stops = listOf(friend)))?.id)
        assertNull(trips.sameRouteAs(trip.copy(start = charger)))
        assertNull(trips.sameRouteAs(trip.copy(stops = listOf(charger))))
    }

    @Test
    fun thePreparationGetsTheStopsAndTheDriversChargersButNoLevel() {
        val s = trip.snapshot(9)
        assertEquals(listOf(friend, charger), s.stopsLeft)
        assertEquals(listOf("FR*1") to listOf("FR*2"), s.pinnedIds to s.excludedIds)
        assertNull(s.socPercent)
        assertFalse(s.guiding)
    }
}
