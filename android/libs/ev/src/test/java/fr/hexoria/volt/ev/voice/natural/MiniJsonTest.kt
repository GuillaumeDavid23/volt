package fr.hexoria.volt.ev.voice.natural

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MiniJsonTest {
    private val text = """{"a":[1,-2.5,3e2,null,true],"b":{"c":"é\n\u00e9\"\\"},"d":12345678901}"""

    @Test
    fun wholeNumbersAreLongsOnlyWhenAsked() {
        val b = mapOf("c" to "é\né\"\\")
        assertEquals(
            mapOf("a" to listOf(1L, -2.5, 300.0, null, true), "b" to b, "d" to 12_345_678_901L),
            MiniJson.parse(text),
        )
        assertEquals(
            mapOf("a" to listOf(1.0, -2.5, 300.0, null, true), "b" to b, "d" to 12_345_678_901.0),
            MiniJson.parseDoubles(text),
        )
    }

    /** A download or a write cut anywhere: always the error that the readers expect, never another one. */
    @Test
    fun aFileCutAnywhereIsMalformed() {
        for (end in 0 until text.length) {
            assertThrows(IllegalArgumentException::class.java) { MiniJson.parse(text.take(end)) }
            assertThrows(IllegalArgumentException::class.java) { MiniJson.parseDoubles(text.take(end)) }
        }
        assertThrows(IllegalArgumentException::class.java) { MiniJson.parse("$text}") }
    }

    @Test
    fun aQuotedTextIsReadBack() {
        val s = "« Kona \"48\" » \\ \n\t\u0001 é"
        assertEquals(s, MiniJson.parse(MiniJson.quote(s)))
    }
}
