package fr.hexoria.volt.ev.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrivalMarkTest {
    @Test
    fun pinWithoutName() {
        assertEquals("om://map?v=1&ll=50.123456,1.987654", ArrivalMark.url(50.1234561, 1.9876541, null))
        assertEquals("om://map?v=1&ll=50.000000,2.000000", ArrivalMark.url(50.0, 2.0, "  "))
    }

    @Test
    fun nameIsEncodedWithoutPlusSigns() {
        assertEquals(
            "om://map?v=1&ll=50.200000,1.900000&n=Le%20Crotoy%20%26%20Saint-Val%C3%A9ry",
            ArrivalMark.url(50.2, 1.9, "Le Crotoy & Saint-Valéry"),
        )
    }

    @Test
    fun negativeCoordinatesUseADot() {
        assertEquals("om://map?v=1&ll=-33.865000,-151.209000", ArrivalMark.url(-33.865, -151.209, null))
    }
}
