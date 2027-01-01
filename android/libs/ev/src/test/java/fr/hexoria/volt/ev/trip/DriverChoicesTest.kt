package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriverChoicesTest {
    private val home = 47.32 to 5.04
    private val far = 48.85 to 2.35

    /** An older trip to the same place left from [far]; the one resumed goes on from the car. */
    @Test
    fun aResumedTripDoesNotKeepTheDepartureOfAnOlderOne() {
        val choices = DriverChoices()
        choices.forDestination("a", null, 0, far)
        choices.restore("a", listOf("kept"), listOf("off"))
        val saved = choices.encode(1000)

        val afterKill = DriverChoices()
        afterKill.forDestination("a", saved, 2000, home)
        assertEquals(setOf("kept"), afterKill.pinned)
        assertEquals(setOf("off"), afterKill.excluded)
    }

    @Test
    fun anAlternativeIsOnlyForItsTrip() {
        val trip = TripRequest("47.32,5.040", "48.0,5.0", emptyList(), "e208", "")
        assertTrue("the position moved a little", trip.sameTripAs(trip.copy(start = "47.33,5.040")))
        assertFalse(trip.sameTripAs(trip.copy(finish = "48.1,5.0")))
        assertFalse(trip.sameTripAs(trip.copy(userStops = listOf("47.5,5.0"))))
        assertFalse(trip.sameTripAs(trip.copy(vehicleId = "kona")))
        assertFalse(trip.sameTripAs(trip.copy(routing = "tolls")))
    }
}
