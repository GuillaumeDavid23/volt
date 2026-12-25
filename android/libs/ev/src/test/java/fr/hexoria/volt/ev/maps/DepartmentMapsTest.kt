package fr.hexoria.volt.ev.maps

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DepartmentMapsTest {
    private val departments = (1..95).filter { it != 20 }.map { "%02d".format(it) } + listOf("2A", "2B")

    @Test
    fun everyDepartmentHasItsMaps() {
        assertEquals(listOf("France_Picardy_Somme"), DepartmentMaps.of("80"))
        assertEquals("Lille has its own map", 2, DepartmentMaps.of("59").size)
        assertEquals(emptyList<String>(), departments.filter { DepartmentMaps.of(it).isEmpty() })
        listOf("", "20", "96", "971", "FR-80").forEach { assertTrue(it, DepartmentMaps.of(it).isEmpty()) }
    }

    /** An unknown id would crash the core: both map lists must have them all. */
    @Test
    fun everyMapIsInTheLists() {
        val named = departments.flatMap(DepartmentMaps::of).toSet()
        for (list in listOf("volt-france/countries.json", "countries.json")) {
            val text = File("../../../data/$list").readText()
            assertEquals(
                list,
                emptyList<String>(),
                named.filter {
                    "\"id\": \"$it\"" !in text &&
                        "\"id\":\"$it\"" !in text
                },
            )
        }
        val offered = Regex("\"id\": ?\"(France_[^\"]+)\",\\s*\"(affiliations|s)\"")
            .findAll(File("../../../data/volt-france/countries.json").readText()).map { it.groupValues[1] }.toSet()
        assertEquals("a map no department names", emptySet<String>(), offered - named)
    }
}
