package fr.hexoria.volt.ev.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyStripTest {
    @Test
    fun directTripHasNoStrip() {
        assertNull(EnergyStrip.of(16.0, emptyList()))
        assertNull(EnergyStrip.of(0.0, listOf(1.0)))
    }

    @Test
    fun royanStopsKeepTheirOrderAndDistance() {
        val s = EnergyStrip.of(697.0, listOf(161.0, 286.0, 336.0, 446.0, 575.0))!!
        assertEquals(7, s.nodes.size)
        assertEquals(EnergyStrip.Kind.START, s.nodes.first().kind)
        assertEquals(EnergyStrip.Kind.END, s.nodes.last().kind)
        assertEquals(5, s.chargeCount)
        assertEquals(161.0 / 697.0, s.nodes[1].fraction, 1e-9)
        val f = s.nodes.map { it.fraction }
        assertEquals(f.sorted(), f)
        assertNull(s.progress)
    }

    @Test
    fun closeStopsAreSpreadApart() {
        val s = EnergyStrip.of(100.0, listOf(50.0, 50.5, 99.9))!!
        val f = s.nodes.map { it.fraction }
        for (i in 1 until f.size) assertTrue("gap at $i: $f", f[i] - f[i - 1] >= EnergyStrip.MIN_GAP - 1e-9)
    }

    @Test
    fun manyStopsStillFit() {
        val s = EnergyStrip.of(100.0, List(30) { 50.0 })!!
        val f = s.nodes.map { it.fraction }
        assertTrue(f.all { it in 0.0..1.0 })
        assertEquals(f.sorted(), f)
    }

    @Test
    fun progressIsClamped() {
        assertEquals(0.5, EnergyStrip.of(200.0, listOf(100.0), 100.0)!!.progress!!, 1e-9)
        assertEquals(1.0, EnergyStrip.of(200.0, listOf(100.0), 250.0)!!.progress!!, 1e-9)
    }
}
