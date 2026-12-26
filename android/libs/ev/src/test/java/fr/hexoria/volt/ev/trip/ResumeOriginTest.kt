package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.trip.ResumeOrigin.Fix
import fr.hexoria.volt.ev.trip.ResumeOrigin.Start
import fr.hexoria.volt.ev.trip.ResumeOrigin.Step
import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeOriginTest {
    private val here = Fix(47.10, 5.01, ageMs = 800)
    private val old = Start(47.00, 4.90, isPosition = false)

    private fun step(fix: Fix?, start: Start?, mapHasFix: Boolean = true, building: Boolean = false) =
        ResumeOrigin.step(fix, start, mapHasFix, building)

    @Test
    fun nothingHappensWithoutAPosition() {
        assertEquals(Step.WAIT, step(null, old))
        assertEquals(Step.WAIT, step(here, null))
    }

    @Test
    fun theLastKnownPlaceIsNotAPosition() {
        val lastKnown = here.copy(ageMs = 20 * 60_000L)
        assertEquals(Step.WAIT, step(lastKnown, old))
        assertEquals(Step.WAIT, step(lastKnown, Start(47.10, 5.01, isPosition = true)))
    }

    @Test
    fun aPositionFromTheFutureIsNotOne() {
        assertEquals(Step.WAIT, step(here.copy(ageMs = -60_000), Start(47.10, 5.01, isPosition = true)))
        assertEquals(Step.READY, step(here.copy(ageMs = -20), Start(47.10, 5.01, isPosition = true)))
    }

    @Test
    fun theTripsOriginIsReplaced() {
        assertEquals(Step.REBUILD, step(here, old))
        // A place just next to the car is still a place: the engine would not follow a route from it.
        assertEquals(Step.REBUILD, step(here, Start(47.10, 5.01, isPosition = false)))
    }

    @Test
    fun aRouteBuiltFromTheLastKnownPlaceIsReplacedToo() =
        assertEquals(Step.REBUILD, step(here, Start(47.00, 4.90, isPosition = true)))

    @Test
    fun theMapMustKnowThePositionFirst() {
        assertEquals(Step.WAIT, step(here, old, mapHasFix = false))
        assertEquals(Step.WAIT, step(here, old, building = true))
    }

    @Test
    fun readyFromTheCarEvenWhenItDroveOnMeanwhile() {
        assertEquals(Step.READY, step(here, Start(47.10, 5.01, isPosition = true)))
        assertEquals(Step.READY, step(here, Start(47.104, 5.013, isPosition = true)))
    }

    @Test
    fun afterAFailureTheRouteIsAskedAgainOnceAMapCoversTheCar() {
        for (step in Step.entries) assertEquals(Step.WAIT, ResumeOrigin.afterFailure(step, false, carHasMap = false))
        assertEquals(Step.REBUILD, ResumeOrigin.afterFailure(Step.READY, startHasMap = false, carHasMap = true))
        // Failed from the same covered place: only another place may change the answer.
        assertEquals(Step.WAIT, ResumeOrigin.afterFailure(Step.READY, startHasMap = true, carHasMap = true))
        assertEquals(Step.REBUILD, ResumeOrigin.afterFailure(Step.REBUILD, startHasMap = true, carHasMap = true))
    }
}
