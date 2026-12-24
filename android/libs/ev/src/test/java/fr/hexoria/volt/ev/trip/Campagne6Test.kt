package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Campaign 6 of the Alpha 4 (C1, C2, C5): the driver's choices never make a trip impossible nor leak to another. */
class Campagne6Test {
    private val royan = "45.6240,-1.0290"
    private val amiens = 49.8941 to 2.2958
    private val ruralStart = 50.250 to 2.040
    private val t0 = 1_700_000_000_000L
    private val minute = 60_000L

    @Test
    fun anotherDepartureToTheSamePlaceStartsWithoutTheOlderTripsChoices() {
        val first = DriverChoices().apply {
            forDestination(royan, null, t0, amiens)
            replaced("FRORVP4901", "FRFASP11568743")
        }
        val disk = first.encode(t0)!!
        val sameTrip = DriverChoices()
        assertTrue(sameTrip.forDestination(royan, disk, t0 + 5 * minute, 49.8950 to 2.2970))
        assertEquals(setOf("FRFASP11568743"), sameTrip.pinned)
        assertEquals(setOf("FRORVP4901"), sameTrip.excluded)

        val otherTrip = DriverChoices()
        assertTrue(otherTrip.forDestination(royan, disk, t0 + 30 * minute, ruralStart))
        assertTrue(otherTrip.pinned.isEmpty())
        assertTrue(otherTrip.excluded.isEmpty())
    }

    @Test
    fun anOlderLineWithoutDepartureIsStillReadBack() {
        val legacy = "$royan|$t0|A|B"
        val back = DriverChoices()
        back.forDestination(royan, legacy, t0 + minute, ruralStart)
        assertEquals(setOf("A"), back.pinned)
        assertEquals(setOf("B"), back.excluded)
    }

    @Test
    fun anExcludedChargerTheOnlyPlanNeedsIsReleased() {
        val c = DriverChoices().apply {
            forDestination("49.0000,2.0000", null, t0, amiens)
            exclude("FRIZFPFAST555")
            exclude("FRORVP8001")
        }
        assertEquals(listOf("FRIZFPFAST555"), c.release(listOf("FRIZFPFAST555", "FRNOTEXCLUDED")))
        assertEquals(setOf("FRORVP8001"), c.excluded)
        assertFalse("FRIZFPFAST555" in c.encode(t0)!!.split('|')[3])
        assertTrue(c.release(emptyList()).isEmpty())
    }
}
