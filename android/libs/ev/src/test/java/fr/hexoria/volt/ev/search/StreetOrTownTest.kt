package fr.hexoria.volt.ev.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreetOrTownTest {
    @Test
    fun aStreetNamedAfterATownIsAStreet() {
        assertTrue(StreetOrTown.namesAStreet("rue Saint-Gilles", "Saint-Gilles"))
        assertTrue(StreetOrTown.namesAStreet("12 avenue de Lyon", "Lyon"))
        assertTrue(StreetOrTown.namesAStreet("Place d'Écully", "Écully"))
        assertTrue(StreetOrTown.namesAStreet("bd des Vosges", "Vosges"))
    }

    @Test
    fun aTownAfterAnythingElseIsTheTown() {
        assertFalse(StreetOrTown.namesAStreet("Saint-Gilles", "Saint-Gilles"))
        assertFalse(StreetOrTown.namesAStreet("gare de Vienne", "Vienne"))
        assertFalse(StreetOrTown.namesAStreet("boulangerie Givors", "Givors"))
        assertFalse(StreetOrTown.namesAStreet("rue Victor Hugo Lyon", "Paris"))
    }
}
