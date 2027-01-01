package fr.hexoria.volt.ev.tables

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSettingsTest {
    private fun parse(features: String = "", numbers: String = "") =
        RemoteSettings.parse("""{"schema": 1, "features": {$features}, "numbers": {$numbers}}""")

    @Test
    fun withoutAFileEverythingIsAsShipped() {
        for (f in RemoteFeature.entries) assertEquals(f.default, RemoteSettings.SHIPPED.isOn(f, bucket = 99))
        for (n in RemoteNumber.entries) {
            assertEquals(n.default, RemoteSettings.SHIPPED.number(n), 0.0)
            assertTrue(n.default in n.min..n.max)
        }
    }

    @Test
    fun aFeatureIsForAShareOfThePhones() {
        val s = parse("\"maps_from_catalog\": 10, \"junction_view\": 0")
        assertTrue(s.isOn(RemoteFeature.MAPS_FROM_CATALOG, bucket = 9))
        assertFalse(s.isOn(RemoteFeature.MAPS_FROM_CATALOG, bucket = 10))
        assertFalse(s.isOn(RemoteFeature.JUNCTION_VIEW, bucket = 0))
        assertTrue(s.isOn(RemoteFeature.MEAL_BREAK, bucket = 99))
        assertTrue(parse("\"maps_from_catalog\": 100").isOn(RemoteFeature.MAPS_FROM_CATALOG, bucket = 99))
    }

    @Test
    fun aNumberOutOfItsBoundsRefusesTheFile() {
        val s = parse(numbers = "\"energy.wltp_to_reference\": 1.25, \"planner.stop_overhead_s\": 600")
        assertEquals(1.25, s.number(RemoteNumber.WLTP_TO_REFERENCE), 0.0)
        assertEquals(600.0, s.number(RemoteNumber.STOP_OVERHEAD_S), 0.0)
        for (bad in listOf("0.9", "1.5", "\"1.2\"", "null")) {
            assertThrows(IllegalArgumentException::class.java) { parse(numbers = "\"energy.wltp_to_reference\": $bad") }
        }
        for (bad in listOf("-1", "101", "true", "50.5")) {
            assertThrows(IllegalArgumentException::class.java) { parse("\"meal_break\": $bad") }
        }
    }

    @Test
    fun whatThisAppDoesNotKnowIsLeftOut() {
        val s = parse("\"a_later_feature\": 100", "\"a.later.number\": 3")
        assertEquals(1.2, s.number(RemoteNumber.WLTP_TO_REFERENCE), 0.0)
        assertThrows(IllegalArgumentException::class.java) { RemoteSettings.parse("""{"schema": 2}""") }
    }
}
