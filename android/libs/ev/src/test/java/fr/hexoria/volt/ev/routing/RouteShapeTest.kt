package fr.hexoria.volt.ev.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteShapeTest {
    /** One point every kilometre, latitudes given. */
    private fun profile(vararg lat: Double) =
        lat.flatMapIndexed { i, v -> listOf(v, 2.0, i * 1000.0, i * 60.0, Double.NaN) }.toDoubleArray()

    private fun roads(vararg kind: Int) = kind.flatMap { listOf(it, 0) }.toIntArray()

    @Test
    fun `counts small roads by the stretch ending at each point`() {
        val shape = RouteShape.of(profile(48.0, 48.01, 48.02, 48.03), roads(0, 6, 1, 7))
        assertEquals(RouteShape(2.0, 0), shape)
    }

    @Test
    fun `a turn back is seen`() {
        assertEquals(1, RouteShape.of(profile(48.0, 48.01, 48.0), roads(0, 3, 3))!!.uTurns)
    }

    @Test
    fun `an unknown map or arrays of two routes say nothing`() {
        assertNull(RouteShape.of(profile(48.0, 48.01, 48.02, 48.03), roads(0, 0, 0, 3))!!.minorKm)
        assertNull(RouteShape.of(profile(48.0, 48.01), roads(0, 3, 3)))
        assertNull(RouteShape.of(null, roads(0, 3)))
    }
}
