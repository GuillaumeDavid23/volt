package fr.hexoria.volt.ev.places

import org.junit.Assert.assertEquals
import org.junit.Test

class PackRegionsTest {
    @Test
    fun everyDepartmentOfFranceHasItsName() {
        assertEquals("Somme", PackRegions.name("FR-80"))
        assertEquals("Pas-de-Calais", PackRegions.name("FR-62"))
        assertEquals("Paris", PackRegions.name("FR-75"))
        assertEquals("Bouches-du-Rhône", PackRegions.name("FR-13"))
        assertEquals("Ain", PackRegions.name("FR-01"))
        assertEquals("Corse-du-Sud", PackRegions.name("FR-2A"))
        assertEquals("Haute-Corse", PackRegions.name("FR-2B"))
        assertEquals("Val-d'Oise", PackRegions.name("FR-95"))
        assertEquals("La Réunion", PackRegions.name("FR-974"))
        assertEquals(101, PackRegions.departmentCount)
    }

    @Test
    fun packsOfSeveralDepartmentsNameThemAll() {
        assertEquals("Somme et Pas-de-Calais", PackRegions.name("FR-80-62"))
        assertEquals("Somme et Pas-de-Calais", PackRegions.name("FR-80+FR-62"))
        assertEquals("Rhône, Isère et Loire", PackRegions.name("FR-69+FR-38+FR-42"))
    }

    @Test
    fun theWholeCountryAndUnknownCodes() {
        assertEquals("France", PackRegions.name("FR"))
        assertEquals("BE-WAL", PackRegions.name("BE-WAL"))
        assertEquals("FR-99", PackRegions.name("FR-99"))
        assertEquals("FR-80-99", PackRegions.name("FR-80-99"))
    }
}
