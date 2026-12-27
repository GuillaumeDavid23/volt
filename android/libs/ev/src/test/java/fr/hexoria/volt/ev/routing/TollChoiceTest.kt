package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import org.junit.Assert.assertEquals
import org.junit.Test

class TollChoiceTest {
    private fun route(km: Double, s: Double, tollKm: Double?, active: Boolean = false) =
        RouteVariant(active, RouteFacts(km, s, tollKm))

    @Test
    fun aTollDetourThatSavesThreeMinutesGivesWayToTheDirectRoad() {
        // Amiens → Arras: A29 + A1 against the D929.
        val routes =
            listOf(route(102.0, 4212.0, 60.0, active = true), route(63.2, 4370.0, 0.0), route(71.0, 4700.0, 0.0))
        assertEquals(1, TollChoice.pick(routes, 0))
    }

    @Test
    fun aTollRouteThatSavesEnoughStaysFirst() {
        val routes = listOf(route(150.0, 5400.0, 120.0, active = true), route(130.0, 6600.0, 0.0))
        assertEquals(0, TollChoice.pick(routes, 0))
    }

    @Test
    fun fiveMinutesAreNotEnoughOnALongTrip() {
        // 6 min saved on 4 h: under 5 % of the toll-free time.
        val routes = listOf(route(400.0, 14040.0, 350.0, active = true), route(380.0, 14400.0, 0.0))
        assertEquals(1, TollChoice.pick(routes, 0))
    }

    @Test
    fun nothingChangesWithoutATollOrWhenOneIsUnknown() {
        assertEquals(0, TollChoice.pick(listOf(route(63.0, 4370.0, 0.0, true), route(70.0, 4400.0, 0.0)), 0))
        assertEquals(0, TollChoice.pick(listOf(route(102.0, 4212.0, null, true), route(63.0, 4370.0, 0.0)), 0))
        assertEquals(0, TollChoice.pick(listOf(route(102.0, 4212.0, 60.0, true), route(63.0, 4370.0, null)), 0))
        assertEquals(0, TollChoice.pick(listOf(route(102.0, 4212.0, 60.0, true)), 0))
    }

    @Test
    fun theFastestTollFreeRouteIsTaken() {
        val routes = listOf(route(80.0, 4500.0, 0.0), route(102.0, 4212.0, 60.0, true), route(63.0, 4370.0, 0.0))
        assertEquals(2, TollChoice.pick(routes, 1))
    }
}
