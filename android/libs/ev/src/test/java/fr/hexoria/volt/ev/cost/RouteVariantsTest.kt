package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteVariantsTest {
    private val perKm: (RouteFacts) -> Money = { Money.of(it.distanceKm * 0.03, Provenance.ESTIMATED) }

    @Test
    fun readsTheEngineSummaryAndSkipsEmptyRoutes() {
        val v = RouteVariant.fromFlat(
            doubleArrayOf(1.0, 120_000.0, 4_000.0, 80_000.0, 90_000.0, 0.0, 0.0, 0.0, 0.0, 0.0),
        )
        assertEquals(1, v.size)
        assertTrue(v[0].active)
        assertEquals(80.0, v[0].facts.tolledKm!!, 1e-9)
        assertEquals(90.0, v[0].motorwayKm!!, 1e-9)
        assertTrue(RouteVariant.fromFlat(null).isEmpty())
    }

    @Test
    fun singleRouteHasNothingToCompare() {
        val one = listOf(RouteVariant(true, RouteFacts(100.0, 3600.0, 0.0)))
        assertNull(VariantComparison.of(one, perKm))
    }

    @Test
    fun motorwayAgainstTollFreeRoadSaysTimeCostAndToll() {
        val variants = listOf(
            RouteVariant(true, RouteFacts(130.0, 4200.0, 90.0)),
            RouteVariant(false, RouteFacts(110.0, 5400.0, 0.0)),
        )
        val c = VariantComparison.of(variants, perKm)!!
        assertEquals(20, c.minutesFaster)
        assertEquals(0.6, c.energyEurMore!!, 1e-9)
        assertEquals(VariantComparison.TollChange.ADDS_TOLL, c.toll)
        assertFalse(c.equivalent)
    }

    @Test
    fun smallDifferencesAreNotPutForward() {
        val variants = listOf(
            RouteVariant(true, RouteFacts(100.0, 3600.0, 0.0)),
            RouteVariant(false, RouteFacts(104.0, 3700.0, 0.0)),
        )
        assertTrue(VariantComparison.of(variants, perKm)!!.equivalent)
    }

    @Test
    fun unknownPriceOrTollCompareNothing() {
        val variants = listOf(
            RouteVariant(true, RouteFacts(100.0, 3600.0, null)),
            RouteVariant(false, RouteFacts(100.0, 3600.0, 0.0)),
        )
        val c = VariantComparison.of(variants) { Money.unknown("x") }!!
        assertNull(c.energyEurMore)
        assertEquals(VariantComparison.TollChange.UNKNOWN, c.toll)
        assertTrue(c.equivalent)
    }
}
