package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.routing.AvoidAreasFile
import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhoneAvoidsTest {
    private val folder = File("/tmp/volt-avoids-${Random.nextLong().toULong()}").apply { mkdirs() }
    private var now = 1_000_000L
    private val avoids = PhoneAvoids(folder.path) { now }

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    @Test
    fun anAreaIsKeptInTheFileOfTheRouterAndChangedThere() {
        assertTrue(avoids.areas.isEmpty())
        assertTrue(avoids.add("zone1", 48.0, 2.0, 10.0, "Centre", strict = true, hours = 0))
        assertTrue(avoids.add("zone2", 49.0, 2.0, 2_000.0, "Travaux", strict = false, hours = 24))
        val (centre, works) = PhoneAvoids(folder.path) { now }.areas
        assertEquals(AvoidAreasFile.MIN_RADIUS_M, centre.radiusM)
        assertNull(centre.expiresAtMs)
        assertEquals(now + 24 * 3_600_000L, works.expiresAtMs)
        assertFalse(works.strict || works.expired)

        val before = avoids.key
        assertTrue(avoids.setStrict(works.id, true) && avoids.setEnabled(centre.id, false))
        assertTrue(avoids.key != before)
        assertTrue(avoids.areas[1].strict)
        assertFalse(avoids.areas[0].enabled)
        now += 25 * 3_600_000L
        assertTrue(avoids.areas[1].expired)
        assertEquals("", avoids.key)

        assertTrue(avoids.remove(centre.id))
        assertEquals(listOf("Travaux"), avoids.areas.map { it.name })
        assertTrue(avoids.restore(centre, 0) && avoids.restore(centre, 0))
        assertEquals(listOf("Centre", "Travaux"), avoids.areas.map { it.name })
    }

    @Test
    fun theReadyMadeAreasStayOutOfTheList() {
        assertTrue(avoids.add("zone3", 48.0, 2.0, 500.0, "Centre", strict = true, hours = 0))
        assertTrue(avoids.set(PhoneAvoidPreset.PARIS, true) && avoids.set(PhoneAvoidPreset.BIG_CITIES, true))
        assertTrue(avoids.set(PhoneAvoidPreset.PARIS, false))
        assertTrue(avoids.isOn(PhoneAvoidPreset.BIG_CITIES))
        assertFalse(avoids.isOn(PhoneAvoidPreset.PARIS))
        assertEquals(1, avoids.areas.size)
        assertTrue(avoids.remove(avoids.areas[0].id))
        assertTrue(avoids.isOn(PhoneAvoidPreset.BIG_CITIES))
    }

    @Test
    fun aForbiddenAreaOnTheWayIsToldOnceForADestination() {
        avoids.add("zone4", 48.05, 2.0, 1_000.0, "Centre", strict = true, hours = 0)
        avoids.add("zone5", 48.05, 2.0, 1_000.0, "Quartier", strict = false, hours = 0)
        fun route(end: Double) = (0..10).flatMap { listOf(48.0 + (end - 48.0) * it / 10, 2.0, 0.0, 0.0, 0.0) }.toDoubleArray()
        val crossed = avoids.crossed(route(48.1), 48.1, 2.0).single()
        assertEquals("Centre", crossed.name)
        assertEquals(2.0, crossed.km, 0.05)
        assertTrue(avoids.crossed(route(48.1), 48.1, 2.0).isEmpty())
        assertEquals(1, avoids.crossed(route(48.2), 48.2, 2.0).size)
        assertTrue(avoids.crossed(DoubleArray(0), 48.3, 2.0).isEmpty())
    }

    @Test
    fun aRefusedFileChangesNothing() {
        val nowhere = PhoneAvoids(File(folder, "missing").path) { now }
        assertFalse(nowhere.add("zone6", 48.0, 2.0, 500.0, "Centre", strict = true, hours = 0))
        assertFalse(nowhere.set(PhoneAvoidPreset.PARIS, true))
        assertTrue(nowhere.areas.isEmpty())
    }
}
