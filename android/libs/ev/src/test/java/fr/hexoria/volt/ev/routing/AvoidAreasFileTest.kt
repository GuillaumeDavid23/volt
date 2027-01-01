package fr.hexoria.volt.ev.routing

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvoidAreasFileTest {
    private val amiens = AvoidZone("a1", "Centre d'Amiens \"test\"", 49.894, 2.2957, 1500.0)
    private val lens = AvoidZone("a2", "Lens", 50.4322, 2.8333, 800.0, strict = false, expiresAtMs = 1_800_000_000_000)

    @Test
    fun roundTripKeepsEveryField() {
        val zones = listOf(amiens, lens.copy(enabled = false))
        assertEquals(zones, AvoidAreasFile.parse(AvoidAreasFile.toJson(zones)))
    }

    /** Same shape as the C++ test Volt_Avoid_ParseFile: polygons are skipped here, unknown keys ignored. */
    @Test
    fun readsTheSharedFormat() {
        val json = """
            {"version": 1, "future": [1, {"x": null}], "areas": [
              {"id": "c", "name": "Amiens", "mode": "prefer", "circle": {"lat": 49.894, "lon": 2.2957, "radiusM": 1500}},
              {"id": "p", "mode": "strict", "polygon": [[50.0, 2.0], [50.1, 2.0], [50.1, 2.1]]}
            ]}
        """.trimIndent()
        val zones = AvoidAreasFile.parse(json)
        assertEquals(1, zones.size)
        assertFalse(zones[0].strict)
        assertEquals(1500.0, zones[0].radiusM, 0.0)
    }

    /** Same string as the C++ test Volt_Avoid_ParseFile. */
    @Test
    fun writesTheFormatTheRouterReads() {
        val zone =
            AvoidZone("k", "Centre \"A\"", 49.894, 2.2957, 1500.0, strict = false, expiresAtMs = 1_800_000_000_000)
        val expected = "{\"version\":1,\"areas\":[{\"id\":\"k\",\"name\":\"Centre \\\"A\\\"\",\"enabled\":true," +
            "\"mode\":\"prefer\",\"expiresAtMs\":1800000000000," +
            "\"circle\":{\"lat\":49.894,\"lon\":2.2957,\"radiusM\":1500}}]}"
        assertEquals(expected, AvoidAreasFile.toJson(listOf(zone)))
    }

    @Test
    fun brokenFileGivesNoZone() {
        assertTrue(AvoidAreasFile.parse("{\"areas\": [").isEmpty())
        assertTrue(AvoidAreasFile.parse("").isEmpty())
    }

    @Test
    fun expiryAndSwitchDecideWhetherAZoneApplies() {
        assertTrue(lens.isActive(1_700_000_000_000))
        assertFalse(lens.isActive(1_800_000_000_000))
        assertFalse(amiens.copy(enabled = false).isActive(0))
    }

    /** A file left by an uninstalled copy of the app cannot be read: /proc/self/mem is one too, even for root. */
    @Test
    fun anUnreadableFileIsReportedIgnoredAndReplaced() {
        val dir = Files.createTempDirectory("avoid").toFile()
        for (name in listOf(AvoidAreasFile.FILE_NAME, VehicleSizeFile.FILE_NAME)) {
            Files.createSymbolicLink(dir.resolve(name).toPath(), Paths.get("/proc/self/mem"))
        }
        val errors = mutableListOf<IOException>()
        val areas = dir.resolve(AvoidAreasFile.FILE_NAME)
        assertEquals(emptyList<AvoidZone>(), AvoidAreasFile.read(areas) { errors += it })
        val size = dir.resolve(VehicleSizeFile.FILE_NAME)
        assertEquals(VehicleSize(), VehicleSizeFile.read(size) { errors += it })
        assertEquals(2, errors.size)
        AvoidAreasFile.write(areas, listOf(lens))
        VehicleSizeFile.write(size, VehicleSize(heightCm = 190))
        assertEquals(listOf(lens), AvoidAreasFile.read(areas))
        assertEquals(190, VehicleSizeFile.read(size).heightCm)
        dir.deleteRecursively()
    }

    @Test
    fun writeReplacesTheFile() {
        val dir = Files.createTempDirectory("avoid").toFile()
        val file = dir.resolve(AvoidAreasFile.FILE_NAME)
        AvoidAreasFile.write(file, listOf(amiens, lens))
        AvoidAreasFile.write(file, listOf(lens))
        assertEquals(listOf(lens), AvoidAreasFile.read(file))
        assertEquals(listOf(AvoidAreasFile.FILE_NAME), dir.list()!!.toList())
        dir.deleteRecursively()
    }
}
