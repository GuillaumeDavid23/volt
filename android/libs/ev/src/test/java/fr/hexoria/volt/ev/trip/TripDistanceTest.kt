package fr.hexoria.volt.ev.trip

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class TripDistanceTest {
    @Test
    fun aShortTripKeepsOneDecimalLikeTheGuidance() {
        assertEquals("1.5", TripDistance.number(1.5, Locale.US))
        assertEquals("1,5", TripDistance.number(1.5, Locale.FRANCE))
        assertEquals("0.4", TripDistance.number(0.4, Locale.US))
        assertEquals("9.9", TripDistance.number(9.94, Locale.US))
    }

    @Test
    fun aVeryShortTripIsNeverZero() {
        assertEquals("0.1", TripDistance.number(0.02, Locale.US))
    }

    @Test
    fun fromTenKilometresTheFigureIsWhole() {
        assertEquals("10", TripDistance.number(9.96, Locale.US))
        assertEquals("27", TripDistance.number(26.6, Locale.US))
        assertEquals("681", TripDistance.number(681.2, Locale.US))
    }
}
