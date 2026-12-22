package fr.hexoria.volt.ev.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedFuelTest {
    @Test
    fun `nothing changes before enough confirmed distance, then slowly`() {
        val one = LearnedFuel().plus(FuelSample(80.0, 6.0, 5.0))
        assertEquals(1.0, one.effectiveFactor, 0.0)
        val some = one.plus(FuelSample(120.0, 9.6, 8.0))
        assertEquals(1.1, some.effectiveFactor, 1e-9)
        val many = (1..10).fold(LearnedFuel()) { l, _ -> l.plus(FuelSample(400.0, 30.0, 25.0)) }
        assertTrue("${many.effectiveFactor}", many.effectiveFactor in 1.18..1.2)
    }

    @Test
    fun `one odd refuel does not move it, a mistyped one is refused`() {
        val steady = (1..6).fold(LearnedFuel()) { l, _ -> l.plus(FuelSample(300.0, 18.0, 18.0)) }
        assertEquals(1.0, steady.plus(FuelSample(300.0, 27.0, 18.0)).effectiveFactor, 1e-9)
        assertSame(steady, steady.plus(FuelSample(300.0, 60.0, 18.0)))
        assertSame(steady, steady.plus(FuelSample(5.0, 0.4, 0.4)))
    }
}
