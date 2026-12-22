package fr.hexoria.volt.ev.garage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelTankTest {
    private val typed = FuelTank().confirmed(30.0, Provenance.MANUAL, 1000)

    @Test
    fun `a typed level becomes an estimate once the car drives`() {
        assertNull(FuelTank().level())
        assertEquals(Provenance.MANUAL, typed.level()!!.provenance)
        val later = typed.drove(50.0, 3.0, 2.8).level()!!
        assertEquals(27.0, later.value, 1e-9)
        assertEquals(Provenance.ESTIMATED, later.provenance)
        assertEquals("the date stays the one of the confirmed level", 1000L, later.asOfMs)
        assertEquals(0.0, typed.drove(900.0, 45.0, 45.0).level()!!.value, 0.0)
    }

    @Test
    fun `an estimate confirms nothing`() {
        assertSame(typed, typed.confirmed(10.0, Provenance.ESTIMATED, 2000))
        assertSame(typed, typed.confirmed(10.0, Provenance.SIMULATED, 2000))
    }

    @Test
    fun `a partial fill adds up a full one gives the capacity`() {
        val driven = typed.drove(50.0, 3.0, 3.0)
        val (some, none) = driven.filled(10.0, false, 45.0, null, 2000)
        assertEquals(37.0, some.level()!!.value, 1e-9)
        assertEquals("still resting on an estimate", Provenance.ESTIMATED, some.level()!!.provenance)
        assertNull(none)
        assertEquals(45.0, driven.filled(40.0, false, 45.0, null, 2000).first.level()!!.value, 1e-9)
        val full = driven.filled(18.0, true, 45.0, null, 2000).first.level()!!
        assertEquals(45.0, full.value, 1e-9)
        assertEquals(Provenance.MANUAL, full.provenance)
        assertNull("unknown before, unknown after", FuelTank().filled(10.0, false, 45.0, null, 1).first.level())
    }

    @Test
    fun `two full tanks and the odometer teach the real consumption`() {
        val first = typed.filled(15.0, true, 45.0, 10_000.0, 2000).first
        val driven = first.drove(380.0, 22.0, 20.0)
        val (partial, _) = driven.filled(10.0, false, 45.0, null, 3000)
        val sample = partial.drove(10.0, 0.6, 0.6).filled(15.0, true, 45.0, 10_400.0, 4000).second!!
        assertEquals(400.0, sample.km, 1e-9)
        assertEquals(25.0, sample.realLiters, 1e-9)
        assertEquals(20.6 * 400 / 390, sample.modelLiters, 1e-9)
    }

    @Test
    fun `driving VoltNav did not see teaches nothing`() {
        val first = typed.filled(15.0, true, 45.0, 10_000.0, 2000).first
        val driven = first.drove(200.0, 12.0, 12.0)
        assertNull(driven.filled(25.0, true, 45.0, 10_400.0, 3000).second)
        assertNull("no odometer", driven.filled(25.0, true, 45.0, null, 3000).second)
        assertNotNull(driven.filled(12.0, true, 45.0, 10_205.0, 3000).second)
    }

    @Test
    fun `kept across restarts`() {
        val full = typed.filled(15.0, true, 45.0, 10_000.0, 2000).first
        for (tank in listOf(FuelTank(), typed, full.drove(3.5, 0.25, 0.5))) {
            assertEquals(tank, FuelTank.decode(tank.encode()))
        }
        assertEquals(FuelTank(), FuelTank.decode("x"))
        assertEquals(FuelTank(), FuelTank.decode(null))
    }

    @Test
    fun `stretches keep the mean speed stops included and skip gaps`() {
        val seen = mutableListOf<Pair<Double, Double>>()
        val stretches = DrivenStretches { km, kmh -> seen += km to kmh }
        var t = 0L
        repeat(61) { stretches.onFix(0.0, t++ * 1000) } // a minute at a light
        repeat(100) { stretches.onFix(10.0, t++ * 1000) }
        assertEquals(1, seen.size)
        assertEquals(1.0, seen[0].first, 1e-9)
        assertEquals(3600.0 / 160, seen[0].second, 0.3)
        t += 600
        stretches.onFix(30.0, t * 1000)
        stretches.flush()
        assertTrue("10 min without GPS are not driven at 30 m/s", seen.size == 1)
    }
}
