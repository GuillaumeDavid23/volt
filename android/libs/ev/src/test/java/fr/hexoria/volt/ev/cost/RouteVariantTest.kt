package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.routing.TollInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteVariantTest {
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
    fun aFewTolledMetresAreNoTollAndNothingKnownIsNotSaidFree() {
        fun toll(km: Double?) = RouteVariant(true, RouteFacts(100.0, 3600.0, km)).toll
        assertEquals(TollInfo.None, toll(0.1))
        assertEquals(TollInfo.Tolled(80.0), toll(80.0))
        assertEquals(TollInfo.Unknown, toll(null))
    }
}
