package fr.hexoria.volt.ev.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleAppearanceTest {
    @Test
    fun defaultIsBlueCarWithHalo() {
        val a = VehicleAppearance.fromKeys(null, null, null)
        assertEquals(MarkerStyle.CAR, a.style)
        assertEquals(VehicleColor.ELECTRIC_BLUE, a.color)
        assertTrue(a.halo)
    }

    @Test
    fun savedKeysRoundTrip() {
        for (style in MarkerStyle.entries) {
            for (color in VehicleColor.entries) {
                val a = VehicleAppearance(style, color, halo = false)
                assertEquals(a, VehicleAppearance.fromKeys(style.key, color.key, a.halo))
            }
        }
    }

    @Test
    fun unknownKeysFallBackToDefault() {
        val a = VehicleAppearance.fromKeys("hovercraft", "chartreuse", true)
        assertEquals(VehicleAppearance.DEFAULT, a)
    }

    @Test
    fun haloColorIsZeroWhenDisabled() {
        assertEquals(0, VehicleAppearance(halo = false).haloArgb)
        assertEquals(VehicleColor.RED.haloArgb, VehicleAppearance(color = VehicleColor.RED).haloArgb)
    }

    @Test
    fun nineOpaqueDistinctColorsWithTranslucentHalos() {
        assertEquals(9, VehicleColor.entries.size)
        assertEquals(9, VehicleColor.entries.map { it.argb }.toSet().size)
        assertEquals(9, VehicleColor.entries.map { it.key }.toSet().size)
        for (c in VehicleColor.entries) {
            assertEquals(0xFF, c.argb ushr 24)
            val haloAlpha = c.haloArgb ushr 24
            assertTrue("${c.key} halo must stay discreet", haloAlpha in 0x20..0x80)
            assertNotEquals(0, c.haloArgb)
        }
    }
}
