package fr.hexoria.volt.ev.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class GuidanceSignalTest {
    private fun signal(
        lost: Boolean = false,
        instruction: Boolean = true,
        building: Boolean = false,
        track: Boolean = false,
        carPark: Boolean = false,
    ) = GuidanceSignal.of(lost, instruction, building, track, carPark)

    @Test
    fun anInstructionIsCurrentOnlyOnTheRouteWithAPosition() {
        assertEquals(GuidanceSignal.LIVE, signal())
        // Another route computed while the present one goes on (a stop being added): the guidance stays.
        assertEquals(GuidanceSignal.LIVE, signal(building = true))
    }

    @Test
    fun leavingTheRouteIsTold() {
        assertEquals(GuidanceSignal.RECALCULATING, signal(instruction = false, building = true))
        assertEquals(GuidanceSignal.OFF_ROUTE, signal(instruction = false))
    }

    @Test
    fun aCarParkIsNotARouteLeft() {
        assertEquals(GuidanceSignal.CAR_PARK, signal(instruction = false, carPark = true))
        // The route replaced inside the car park is not worth a word either.
        assertEquals(GuidanceSignal.CAR_PARK, signal(instruction = false, building = true, carPark = true))
        assertEquals(GuidanceSignal.LIVE, signal(carPark = true))
        assertEquals(GuidanceSignal.POSITION_LOST, signal(lost = true, instruction = false, carPark = true))
    }

    @Test
    fun aLostPositionComesFirst() {
        assertEquals(GuidanceSignal.POSITION_LOST, signal(lost = true))
        assertEquals(GuidanceSignal.POSITION_LOST, signal(lost = true, instruction = false, building = true))
        assertEquals(GuidanceSignal.POSITION_LOST, signal(lost = true, track = true))
    }

    @Test
    fun aTrackKeepsItsOwnWords() {
        assertEquals(GuidanceSignal.LIVE, signal(instruction = false, track = true))
    }
}
