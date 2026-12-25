package fr.hexoria.volt.ev.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvoidPresetsTest {
    private val own = AvoidZone("k", "Centre", 49.894, 2.2957, 1500.0)

    @Test
    fun presetZonesAreAvoidedNotForbiddenAndSkippedWhenInside() {
        for (preset in AvoidPreset.entries) {
            assertTrue(preset.zones.isNotEmpty())
            for (z in preset.zones) {
                assertFalse(z.strict)
                assertTrue(z.skipWhenInside)
                assertTrue(z.id.startsWith(preset.idPrefix))
                assertTrue(z.radiusM in AvoidAreasFile.MIN_RADIUS_M..AvoidAreasFile.MAX_RADIUS_M)
            }
        }
        assertEquals(listOf("Paris"), AvoidPreset.PARIS.zones.map { it.name })
    }

    @Test
    fun applyKeepsTheDriverZonesAndReplacesThePresetOnes() {
        val withParis = AvoidPreset.apply(listOf(own), setOf(AvoidPreset.PARIS))
        assertEquals(own, withParis.first())
        assertEquals(setOf(AvoidPreset.PARIS), AvoidPreset.enabledIn(withParis))

        val withCities = AvoidPreset.apply(withParis, setOf(AvoidPreset.BIG_CITIES))
        assertEquals(own, withCities.first())
        assertEquals(setOf(AvoidPreset.BIG_CITIES), AvoidPreset.enabledIn(withCities))
        assertEquals(1 + AvoidPreset.BIG_CITIES.zones.size, withCities.size)

        assertEquals(listOf(own), AvoidPreset.apply(withCities, emptySet()))
        assertTrue(AvoidPreset.enabledIn(listOf(own)).isEmpty())
        assertFalse(AvoidPreset.isPreset(own))
    }

    @Test
    fun presetsAreWrittenSkippingWhenInside() {
        val json = AvoidAreasFile.toJson(AvoidPreset.PARIS.zones)
        assertEquals(
            "{\"version\":1,\"areas\":[{\"id\":\"preset:paris:0\",\"name\":\"Paris\",\"enabled\":true," +
                "\"mode\":\"prefer\",\"skipWhenInside\":true,\"circle\":{\"lat\":48.8566,\"lon\":2.3522," +
                "\"radiusM\":12000}}]}",
            json,
        )
        assertEquals(AvoidPreset.PARIS.zones, AvoidAreasFile.parse(json))
        assertFalse(AvoidAreasFile.parse(AvoidAreasFile.toJson(listOf(own))).single().skipWhenInside)
    }
}
