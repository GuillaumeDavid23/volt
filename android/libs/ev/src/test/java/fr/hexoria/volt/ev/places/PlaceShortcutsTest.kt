package fr.hexoria.volt.ev.places

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaceShortcutsTest {
    private val home = PlaceShortcut(ShortcutKind.HOME, "12 rue des Lilas; Abbeville", 50.1054, 1.8332)

    @Test
    fun roundTripsThroughTheCodecWithSeparatorsInTheName() {
        val decoded = PlaceShortcutCodec.decode(ShortcutKind.HOME, PlaceShortcutCodec.encode(home))
        assertEquals(home.copy(lat = decoded!!.lat, lon = decoded.lon), decoded)
        assertEquals(home.lat, decoded.lat, 1e-7)
        assertEquals(home.lon, decoded.lon, 1e-7)
    }

    @Test
    fun encodingDoesNotDependOnTheLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("50.1054000;1.8332000;Maison", PlaceShortcutCodec.encode(home.copy(name = "Maison")))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun damagedValuesDecodeToNotSet() {
        val damaged = listOf(
            null,
            "",
            "50.1;1.8",
            "x;1.8;Maison",
            "50.1;y;Maison",
            "50.1;1.8;  ",
            "91;1.8;Maison",
            "50;181;Maison",
            "NaN;1;A",
        )
        damaged.forEach { assertNull(it, PlaceShortcutCodec.decode(ShortcutKind.WORK, it)) }
    }

    @Test
    fun rejectsInvalidPlaces() {
        assertThrows(IllegalArgumentException::class.java) { PlaceShortcut(ShortcutKind.WORK, " ", 50.0, 1.0) }
        assertThrows(IllegalArgumentException::class.java) { PlaceShortcut(ShortcutKind.WORK, "A", Double.NaN, 1.0) }
    }

    @Test
    fun straightLineDistanceAbbevilleToAmiens() {
        // Abbeville station to Amiens station: about 41 km as the crow flies.
        val amiens = PlaceShortcut(ShortcutKind.WORK, "Amiens", 49.8906, 2.3078)
        assertEquals(41.0, amiens.straightLineKmFrom(home.lat, home.lon), 1.5)
    }

    @Test
    fun distanceLabels() {
        assertNull(ShortcutDistance.label(null))
        assertNull(ShortcutDistance.label(Double.NaN))
        assertNull(ShortcutDistance.label(-1.0))
        assertEquals("< 0,1 km", ShortcutDistance.label(0.05, Locale.FRANCE))
        assertEquals("8,4 km", ShortcutDistance.label(8.44, Locale.FRANCE))
        assertEquals("8.4 km", ShortcutDistance.label(8.44, Locale.US))
        assertEquals("41 km", ShortcutDistance.label(40.6, Locale.FRANCE))
    }
}
