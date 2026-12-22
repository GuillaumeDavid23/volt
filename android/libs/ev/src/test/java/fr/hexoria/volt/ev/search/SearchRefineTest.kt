package fr.hexoria.volt.ev.search

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRefineTest {
    @Test
    fun everyWordTypedMustBeginAWordOfTheResult() {
        val market = listOf("Carrefour Market", "Supermarché", "Rue du Moulin, Rue")
        assertTrue(SearchRefine.stillMatches("carrefour m", market))
        assertTrue(SearchRefine.stillMatches("Carref MARK", market))
        assertTrue(SearchRefine.stillMatches("supermarche rue", market))
        assertFalse(SearchRefine.stillMatches("carrefour city", market))
        assertFalse(SearchRefine.stillMatches("arref", market))
    }

    @Test
    fun accentsPunctuationAndMissingTextsAreIgnored() {
        assertTrue(SearchRefine.stillMatches("credit agri", listOf("Crédit Agricole", null)))
        assertFalse(SearchRefine.stillMatches("macdo", listOf("McDonald's")))
        assertTrue(SearchRefine.stillMatches("e.lec", listOf("E.Leclerc Drive")))
        assertTrue(SearchRefine.stillMatches("  ", listOf("Anything")))
    }

    @Test
    fun theListOnlyShrinksAndNeverEmpties() {
        val rows = listOf(
            listOf("Carrefour Market", "Supermarché"),
            listOf("Carrefour City", "Supérette"),
            listOf("Carrosserie Martin", "Garage"),
        )
        assertArrayEquals(intArrayOf(0, 1), SearchRefine.keep("carrefour", rows))
        assertNull(SearchRefine.keep("car", rows))
        assertNull(SearchRefine.keep("lidl", rows))
    }

    @Test
    fun shortQueriesAreCountedOnLettersAndDigits() {
        assertEquals(1, SearchRefine.significantChars("l'"))
        assertEquals(2, SearchRefine.significantChars("A1"))
        assertEquals(2, SearchRefine.significantChars(" W C "))
        assertTrue(SearchRefine.significantChars("b") < SearchRefine.MIN_ENGINE_CHARS)
    }

    @Test
    fun aOneLetterWordAfterOthersWaitsLonger() {
        assertEquals(SearchRefine.SHORT_LAST_WORD_DEBOUNCE_MS, SearchRefine.debounceMs("carrefour m"))
        assertEquals(SearchRefine.DEBOUNCE_MS, SearchRefine.debounceMs("carrefour ma"))
        assertEquals(SearchRefine.DEBOUNCE_MS, SearchRefine.debounceMs("carrefour "))
        assertEquals(SearchRefine.DEBOUNCE_MS, SearchRefine.debounceMs("bk"))
    }
}
