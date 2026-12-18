package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryRelaxerTest {
    @Test
    fun dropsWordsAbsentFromTheStoredName() {
        // FB-010: OpenStreetMap only holds "Le Royal Kébab" in Crécy-en-Ponthieu.
        assertEquals("Kebab", SearchQueryRelaxer.relax("My Kebab House"))
    }

    @Test
    fun dropsFrenchArticlesAndShortWords() {
        assertEquals("Boulangerie Cochin", SearchQueryRelaxer.relax("la Boulangerie de Cochin"))
        assertEquals("Royal Kébab", SearchQueryRelaxer.relax("Le Royal Kébab"))
        assertEquals("Maya", SearchQueryRelaxer.relax("chez Maya"))
    }

    @Test
    fun comparesWithoutAccentsOrCase() {
        assertEquals("Cyrano", SearchQueryRelaxer.relax("LE Cyrano"))
        assertEquals("Crécy", SearchQueryRelaxer.relax("Crécy à"))
    }

    @Test
    fun keepsNumbers() {
        assertEquals("40 route Rue", SearchQueryRelaxer.relax("40 route de Rue"))
    }

    @Test
    fun returnsNullWhenNothingWouldChange() {
        assertNull(SearchQueryRelaxer.relax("Amiens"))
        assertNull(SearchQueryRelaxer.relax("Pharmacie Maye"))
        assertNull(SearchQueryRelaxer.relax("   "))
    }

    @Test
    fun returnsNullWhenNothingWouldRemain() {
        assertNull(SearchQueryRelaxer.relax("the house"))
        assertNull(SearchQueryRelaxer.relax("le la"))
    }

    @Test
    fun collapsesSpaces() {
        assertEquals("Kebab Crécy", SearchQueryRelaxer.relax("  my   Kebab  Crécy "))
    }
}
