package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ResumeStartTest {
    private val start = ResumeStart().apply { allow("trip-a", "47.3200,5.0400", nowMs = 1_000) }

    private fun of(trip: String? = "trip-a", plan: String? = "47.3200,5.0400", nowMs: Long = 2_000) =
        start.of(trip, plan, nowMs)

    @Test
    fun forTheResumedTripOnly() {
        assertNotNull(of())
        assertEquals(false, of()?.byHand)
        assertNull(of(trip = "trip-b"))
        // Lost: coming back to the first trip does not give it again.
        assertNull(of())
    }

    @Test
    fun anotherDestinationTakesItBack() {
        assertNull(of(plan = "48.8000,2.3000"))
        assertNull(of())
    }

    @Test
    fun aClosedTripTakesItBack() {
        assertNull(of(trip = null))
        assertNull(of())
    }

    @Test
    fun routePointsBeingReplacedOnlySuspendIt() {
        assertNull(of(plan = null))
        assertNotNull(of())
    }

    @Test
    fun itExpires() {
        assertNotNull(of(nowMs = 1_000 + ResumeStart.WINDOW_MS))
        assertNull(of(nowMs = 1_001 + ResumeStart.WINDOW_MS))
        assertNull(of())
    }

    @Test
    fun revoked() {
        start.revoke()
        assertNull(of())
    }

    @Test
    fun theSameDestinationThroughOtherStopsOrInAnotherCarIsAnotherPlan() {
        val plan = ResumeStart.planOf("e-208", listOf("47.2000,5.0000"), "47.3200,5.0400")
        assertEquals(plan, ResumeStart.planOf("e-208", listOf("47.2000,5.0000"), "47.3200,5.0400"))
        assertNotEquals(plan, ResumeStart.planOf("e-208", emptyList(), "47.3200,5.0400"))
        assertNotEquals(plan, ResumeStart.planOf("kona", listOf("47.2000,5.0000"), "47.3200,5.0400"))
        assertNotEquals(plan, ResumeStart.planOf(null, listOf("47.2000,5.0000"), "47.3200,5.0400"))
    }
}
