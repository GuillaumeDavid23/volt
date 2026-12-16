package fr.hexoria.volt.ev.voice.natural

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class UnigramTokenizerTest {
    private fun resource(name: String) =
        requireNotNull(javaClass.classLoader?.getResource("natural/$name")) { name }.readText()

    private val tokenizer = UnigramTokenizer.fromTokenizerJson(resource("tokenizer-fr.json"))
    private val golden = MiniJson.parse(resource("tokenizer-golden.json")).asList().map { it.asMap() }
    private val text = NaturalText(
        mapOf(
            "\"" to "", "“" to "", "”" to "", "„" to "", "«" to "", "»" to "",
            "’" to "'", "‘" to "'", ":" to ",", "(" to "", ")" to "", "[" to "", "]" to "",
            "–" to ",",
        ),
        removeSemicolons = true,
    )

    @Test
    fun idsMatchHuggingFaceTokenizers() {
        assertEquals(4000, tokenizer.vocabSize)
        for (g in golden) {
            val expected = g["ids"].asList().map { it.asInt() }.toIntArray()
            assertArrayEquals(g["text"] as String, expected, tokenizer.encode(g["text"] as String))
        }
    }

    @Test
    fun preparedTextMatchesPocketTts() {
        for (g in golden) {
            val p = text.prepare(g["text"] as String)
            assertEquals(g["text"] as String, g["prepared"], p.text)
            assertEquals(g["text"] as String, g["frames_after_eos"].asInt(), p.framesAfterEos)
        }
    }

    @Test
    fun unknownCharactersFallBackToUtf8Bytes() {
        // U+1F697 (car) is not in the vocabulary: four byte tokens <0xF0><0x9F><0x9A><0x97>.
        val ids = tokenizer.encode("🚗")
        assertEquals(listOf(4 + 0xF0, 4 + 0x9F, 4 + 0x9A, 4 + 0x97), ids.takeLast(4))
    }
}
