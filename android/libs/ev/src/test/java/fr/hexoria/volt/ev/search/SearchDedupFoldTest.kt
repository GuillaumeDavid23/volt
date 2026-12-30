package fr.hexoria.volt.ev.search

import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchDedupFoldTest {
    /** How a name was folded until the 6.2: two patterns compiled at every call. */
    private fun before(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

    @Test
    fun namesAreFolded() {
        assertEquals("evreux l hopital 2", SearchDedup.fold("  Évreux — L’Hôpital, 2 "))
        assertEquals("", SearchDedup.fold(" … "))
        assertEquals("", SearchDedup.fold(""))
    }

    @Test
    fun theFastWayGivesTheSameNames() {
        val letters = "aZ09 -'’éÉçÇœßİıK\u0301\u030AÅ東Ωñ.,\t😀"
        val random = Random(63)
        repeat(20_000) {
            val name = String(CharArray(random.nextInt(0, 14)) { letters[random.nextInt(letters.length)] })
            assertEquals(name, before(name), SearchDedup.fold(name))
        }
    }
}
