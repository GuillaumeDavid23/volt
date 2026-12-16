package fr.hexoria.volt.ev.voice.natural

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalTextTest {
    private val text = NaturalText(emptyMap(), removeSemicolons = false)

    @Test
    fun collapsesAsciiAndNoBreakSpaces() {
        assertEquals("Dans 300 mètres, tournez à droite !", text.prepare("dans 300 mètres,\t tournez à droite !").text)
    }
}
