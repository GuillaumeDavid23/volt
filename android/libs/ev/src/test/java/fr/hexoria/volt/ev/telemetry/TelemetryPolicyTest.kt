package fr.hexoria.volt.ev.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryPolicyTest {
    @Test
    fun refusesPersonalAndSecretKeysButNotLookAlikes() {
        val clean = TelemetryPolicy.sanitize(
            mapOf(
                "token" to "abc",
                "authToken" to "abc",
                "home_lat" to 1.0,
                "destination_address" to "12 rue X",
                "search_query" to "kebab",
                "vin" to "VF3...",
                "vehicle_name" to "Ma voiture",
                "driving" to true,
                "speed_mps" to 12.5,
                "soc_pct" to 37.0,
            ),
            LocationPrecision.PRECISE,
        )
        assertEquals(setOf("driving", "speed_mps", "soc_pct"), clean.keys)
    }

    @Test
    fun coarseLocationRoundsToAboutOneKilometre() {
        val clean = TelemetryPolicy.sanitize(mapOf("lat" to 50.123456, "lon" to 2.987654), LocationPrecision.COARSE)
        assertEquals(50.12, clean["lat"] as Double, 1e-9)
        assertEquals(2.99, clean["lon"] as Double, 1e-9)
    }

    @Test
    fun noLocationDropsCoordinatesButKeepsAltitude() {
        val clean = TelemetryPolicy.sanitize(
            mapOf("lat" to 50.1, "lon" to 2.9, "alt_m" to 80.0),
            LocationPrecision.NONE,
        )
        assertEquals(setOf("alt_m"), clean.keys)
    }

    @Test
    fun preciseLocationKeepsCoordinatesAndNestedOnesAreAlwaysDropped() {
        val clean = TelemetryPolicy.sanitize(
            mapOf("lat" to 50.123456, "lon" to Double.NaN, "stop" to mapOf("lat" to 1.0, "kw" to 50)),
            LocationPrecision.PRECISE,
        )
        assertEquals(50.123456, clean["lat"] as Double, 0.0)
        assertFalse("NaN coordinate dropped", clean.containsKey("lon"))
        assertEquals(mapOf("kw" to 50), clean["stop"])
    }

    @Test
    fun boundsStringsListsAndDepth() {
        val clean = TelemetryPolicy.sanitize(
            mapOf(
                "reason" to "x".repeat(500),
                "stack" to "y".repeat(500),
                "list" to (1..1000).toList(),
                "a" to mapOf("b" to mapOf("c" to mapOf("d" to 1))),
            ),
            LocationPrecision.COARSE,
        )
        assertEquals(TelemetryPolicy.MAX_STRING + 1, (clean["reason"] as String).length)
        assertEquals(500, (clean["stack"] as String).length)
        assertEquals(TelemetryPolicy.MAX_LIST, (clean["list"] as List<*>).size)
        assertNull(((clean["a"] as Map<*, *>)["b"] as Map<*, *>)["c"])
    }

    @Test
    fun typeNames() {
        assertTrue(TelemetryPolicy.validType("energy_sample"))
        assertTrue(TelemetryPolicy.validType("obd.link"))
        assertFalse(TelemetryPolicy.validType("Energy"))
        assertFalse(TelemetryPolicy.validType(""))
        assertFalse(TelemetryPolicy.validType("a b"))
    }

    @Test
    fun jsonEscapesAndNumbers() {
        val s = Json.write(
            mapOf(
                "s" to "a\"b\\c\nd\u0001",
                "d" to 1.5,
                "i" to 3.0,
                "n" to Double.NaN,
                "l" to listOf(1, null),
            ),
        )
        assertEquals("{\"s\":\"a\\\"b\\\\c\\nd\\u0001\",\"d\":1.5,\"i\":3,\"n\":null,\"l\":[1,null]}", s)
    }

    @Test
    fun pseudonymIsStableAndSalted() {
        assertEquals(Pseudonym.of("s1", "car"), Pseudonym.of("s1", "car"))
        assertFalse(Pseudonym.of("s1", "car") == Pseudonym.of("s2", "car"))
        assertEquals(16, Pseudonym.of("s1", "car").length)
    }
}
