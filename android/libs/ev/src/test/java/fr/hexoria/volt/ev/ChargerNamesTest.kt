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
    fun realNamesStay() {
        assertEquals("NORAUTO - TOURS ST CYR SUR LOIRE", ChargerNames.readable("NORAUTO - TOURS ST CYR SUR LOIRE", "X"))
        assertEquals("Aire de Garnache A10", ChargerNames.readable(" Aire de Garnache A10 ", null))
        assertEquals("IONITY", ChargerNames.readable("IONITY", null))
    }
}
