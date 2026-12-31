package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RoutePoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotorwayAreasTest {
    private val metersPerDeg = 111_195.0

    /** Due east along the equator at [kmh], one point per kilometre: south is on the right. */
    private fun route(km: Int, kmh: Double = 126.0) =
        (0..km).map { RoutePoint(0.0, it * 1_000 / metersPerDeg, it * 1_000.0, it * 3_600 / kmh) }

    private fun area(
        km: Double,
        northM: Double = -150.0,
        services: Boolean = false,
        offers: Set<AreaOffer> = emptySet(),
        name: String = "",
    ) = MotorwayArea(northM / metersPerDeg, km * 1_000 / metersPerDeg, km * 1_000, 250.0, services, offers, name)

    private fun charger(km: Double, northM: Double) = ChargingStation(
        id = "$km/$northM",
        name = "",
        lat = northM / metersPerDeg,
        lon = km * 1_000 / metersPerDeg,
        maxPowerKw = 300.0,
        connectors = setOf(Connector.CCS),
        source = "test",
    )

    // --- What the engine sends ---

    @Test
    fun linesOfTheEngineAreRead() {
        val lines = listOf("1234.6;49.500000;2.250000;310.0;1;5;Nord; Sud", "2000.0;49.6;2.3;0.0;0;0;")
        val (services, rest) = MotorwayAreas.parse(lines, fromM = 40_000.0)
        val offers = setOf(AreaOffer.FOOD, AreaOffer.TOILETS)
        assertEquals(MotorwayArea(49.5, 2.25, 41_234.6, 310.0, true, offers, "Nord; Sud"), services)
        assertEquals(MotorwayArea(49.6, 2.3, 42_000.0, 0.0, false, emptySet(), ""), rest)
    }

    @Test
    fun aLineThatCannotBeReadIsLeftOut() {
        assertTrue(MotorwayAreas.parse(listOf("", "1;2;3", "x;49.6;2.3;0.0;0;0;Name"), 0.0).isEmpty())
    }

    @Test
    fun anAreaNextToASmallRoadIsNotForIt() {
        assertTrue(MotorwayAreas.onFastRoad(route(20), 7_500.0))
        assertTrue(MotorwayAreas.onFastRoad(route(20, kmh = 90.0), 7_500.0))
        assertFalse(MotorwayAreas.onFastRoad(route(20, kmh = 80.0), 7_500.0))
        assertFalse(MotorwayAreas.onFastRoad(route(20), 21_000.0))
        assertFalse(MotorwayAreas.onFastRoad(emptyList(), 0.0))
    }

    // --- Charging ---

    @Test
    fun aChargerOfTheAreaIsTold() {
        val seen = MotorwayAreas.withChargers(area(5.0), route(10), listOf(charger(5.1, -120.0)))
        assertEquals(setOf(AreaOffer.CHARGE), seen.offers)
    }

    @Test
    fun aChargerOfTheAreaAcrossTheMotorwayIsNot() {
        val across = charger(5.0, 60.0)
        assertTrue(MotorwayAreas.withChargers(area(5.0), route(10), listOf(across)).offers.isEmpty())
    }

    @Test
    fun aChargerFurtherOnIsNot() {
        val near = charger(5.6, -150.0)
        assertTrue(MotorwayAreas.withChargers(area(5.0), route(10), listOf(near)).offers.isEmpty())
    }

    // --- The router's answer ---

    @Test
    fun theRouterIsAskedWithThePlaceOnTheRoute() {
        assertArrayEquals(
            doubleArrayOf(0.0, 5_000 / metersPerDeg, 5_000.0),
            MotorwayAreas.encode(listOf(area(5.0, northM = 0.0))),
            1e-9,
        )
    }

    @Test
    fun onlyTheAreasThisCarriagewayReachesAreKept() {
        val asked = listOf(area(5.0, name = "Near"), area(8.0, name = "Across"), area(12.0, name = "No road"))
        val checked = MotorwayAreas.checked(asked, doubleArrayOf(0.0, 70.0, 300.0, 0.0, 900.0, 25_000.0, 2.0, 0.0, 0.0))
        assertEquals(listOf("Near"), checked.reached.map { it.name })
        assertTrue(checked.unanswered.isEmpty())
    }

    @Test
    fun withoutAnAnswerNothingIsToldAndTheAreaIsAskedAgain() {
        val asked = listOf(area(5.0), area(12.0))
        val none = MotorwayAreas.checked(asked, null)
        assertTrue(none.reached.isEmpty())
        assertEquals(asked, none.unanswered)
        val late = MotorwayAreas.checked(asked, doubleArrayOf(0.0, 70.0, 0.0, 3.0, 0.0, 0.0))
        assertEquals(asked.take(1), late.reached)
        assertEquals(asked.drop(1), late.unanswered)
    }

    @Test
    fun onePlaceDrawnTwiceIsSaidOnce() {
        val asked = listOf(
            area(5.0, offers = setOf(AreaOffer.TOILETS), name = "Aire"),
            area(5.4, services = true, offers = setOf(AreaOffer.FOOD), name = "Aire de services"),
            area(9.0, name = "Next"),
        )
        val (first, second) = MotorwayAreas.checked(asked, DoubleArray(9)).reached
        assertEquals("Aire de services", first.name)
        assertEquals(setOf(AreaOffer.FOOD, AreaOffer.TOILETS), first.offers)
        assertEquals("Next", second.name)
    }

    // --- When it is shown and said ---

    private val watch = MotorwayAreaWatch()

    private fun at(km: Double, vararg areas: MotorwayArea, stops: List<Pair<Double, Double>> = emptyList()) =
        watch.update(areas.toList(), km * 1_000, 300_000.0, stops)

    @Test
    fun aServiceAreaIsSaidOnceAndShownUntilItsExit() {
        val services = area(100.0, services = true)
        assertNull(at(89.9, services).shown)
        assertEquals(services, at(90.1, services).say?.area)
        val later = at(95.0, services)
        assertNull(later.say)
        assertEquals(5_000.0, later.shown!!.distanceM, 1.0)
        assertNotNull(at(99.5, services).shown)
        assertNull(at(99.7, services).shown)
    }

    @Test
    fun aPlainRestAreaIsShownFromCloserAndNeverSaid() {
        val rest = area(100.0, offers = setOf(AreaOffer.TOILETS))
        assertNull(at(94.0, rest).shown)
        assertEquals(rest, at(95.5, rest).shown?.area)
        assertNull(at(96.0, rest).say)
    }

    @Test
    fun aRestAreaWhereTheCarCanChargeIsSaid() {
        assertNotNull(at(91.0, area(100.0, offers = setOf(AreaOffer.CHARGE))).say)
    }

    @Test
    fun aServiceAreaIsSaidEvenWithARestAreaBeforeIt() {
        val rest = area(100.0)
        val services = area(101.0, services = true)
        val told = at(95.5, rest, services)
        assertEquals(rest, told.shown?.area)
        assertEquals(services, told.say?.area)
    }

    @Test
    fun aRouteBuiltAgainDoesNotSayTheAreaAgain() {
        val services = area(100.0, services = true)
        assertNotNull(at(91.0, services).say)
        assertNull(watch.update(listOf(services.copy(routeM = 8_000.0)), 0.0, 200_000.0, emptyList()).say)
        watch.reset()
        assertNotNull(at(91.0, services).say)
    }

    @Test
    fun anAreaFoundTooLateIsShownOnly() {
        val told = at(98.5, area(100.0, services = true))
        assertNotNull(told.shown)
        assertNull(told.say)
    }

    @Test
    fun nothingNearTheEndOfTheTripNorWhereTheCarStopsAnyway() {
        val nothing = MotorwayAreaWatch.Told(null, null)
        assertEquals(nothing, at(275.0, area(281.0, services = true)))
        val services = area(100.0, services = true)
        assertEquals(nothing, at(95.0, services, stops = listOf(services.lat to services.lon)))
        assertEquals(nothing, at(95.0))
    }
}
