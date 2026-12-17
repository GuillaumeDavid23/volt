package fr.hexoria.volt.ev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargerNamesTest {
    @Test
    fun identifiersBecomeTheNetwork() {
        assertEquals("Lidl France", ChargerNames.readable("LFR3108EVCP02", "Lidl France"))
        assertEquals("Tohmo", ChargerNames.readable("Tohmo/83989879-7b90-4f9a-92b8-570ba48ec927", "Tohmo"))
        assertEquals("Ionity", ChargerNames.readable("FR*ION*E12345", "Ionity"))
        assertNull(ChargerNames.readable("LFR3108EVCP02", null))
        assertNull(ChargerNames.readable("  ", " "))
    }

    @Test
    fun realNamesStayReadable() {
        assertEquals("Norauto - Tours St Cyr sur Loire", ChargerNames.readable("NORAUTO - TOURS ST CYR SUR LOIRE", "X"))
        assertEquals("Aire de Garnache A10", ChargerNames.readable(" Aire de Garnache A10 ", null))
        assertEquals("Ionity", ChargerNames.readable("IONITY", null))
        assertEquals("Ionity", ChargerNames.readable("LFR3108EVCP02", "IONITY"))
    }

    @Test
    fun capitalsBecomeOrdinaryCase() {
        assertEquals("Ionity Aire de Bapaume", ChargerNames.tidy("IONITY AIRE DE BAPAUME"))
        assertEquals("Izivia", ChargerNames.tidy("IZIVIA"))
        assertEquals("TotalEnergies Saintes", ChargerNames.tidy("TOTALENERGIES SAINTES"))
        assertEquals("Aire de l'Orée de Sologne", ChargerNames.tidy("AIRE DE L'ORÉE DE SOLOGNE"))
        assertEquals("L'Isle-Adam", ChargerNames.tidy("L'ISLE-ADAM"))
        assertEquals("Saint-Jean-d'Angély", ChargerNames.tidy("SAINT-JEAN-D'ANGÉLY"))
    }

    @Test
    fun acronymsAndCodesStay() {
        assertEquals("SDE80 Amiens", ChargerNames.tidy("SDE80 AMIENS"))
        assertEquals("TE Parking ZI Nord", ChargerNames.tidy("TE PARKING ZI NORD"))
        assertEquals("Aire A10", ChargerNames.tidy("AIRE A10"))
    }

    @Test
    fun mixedCaseIsLeftAsWritten() {
        assertEquals("Fastned Niort", ChargerNames.tidy("Fastned Niort"))
        assertEquals("eborn Lidl", ChargerNames.tidy("eborn Lidl"))
        assertEquals("123", ChargerNames.tidy("123"))
    }
}
