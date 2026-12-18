package fr.hexoria.volt.ev.voice.natural

/** A sentence ready for the model, with the number of frames to keep after the end-of-speech signal. */
data class PreparedText(val text: String, val framesAfterEos: Int)

/**
 * Port of Pocket TTS `prepare_text_prompt` (pocket-tts 4.0.1, MIT, © Kyutai; notice in data/copyright.html)
 * for the French model: character replacements
 * from the model config, capital first letter, final punctuation. The model mispronounces or repeats the last
 * word of a sentence that does not end with a period, and stops too early on very short prompts without the
 * extra frames. Navigation text is normalised before ([fr.hexoria.volt.ev.voice.SpeechNormalizer]).
 */
class NaturalText(private val replaceCharacters: Map<String, String>, private val removeSemicolons: Boolean) {
    fun prepare(raw: String): PreparedText {
        var text = raw.trim()
        for ((from, to) in replaceCharacters) text = text.replace(from, to)
        text = text.split(WHITESPACE).filter { it.isNotEmpty() }.joinToString(" ")
        text = STRAY_AFTER_END.replace(text, "$1")
        require(text.isNotEmpty()) { "empty text" }
        if (removeSemicolons) text = text.replace(';', ',')
        val words = text.split(' ').size
        val framesAfterEos = (if (words <= SHORT_PROMPT_WORDS) 3 else 1) + EXTRA_FRAMES
        if (!text[0].isUpperCase()) text = text[0].uppercase() + text.substring(1)
        return PreparedText(ensureTerminalPunctuation(text), framesAfterEos)
    }

    private fun ensureTerminalPunctuation(text: String): String {
        val core = text.trimEnd { it in CLOSERS || it == ' ' }
        val closers = text.substring(core.length).trim()
        return when {
            core.isEmpty() || core.last() in TERMINAL -> text
            core.last() in WEAK -> core.trimEnd { it in WEAK || it == ' ' } + "." + closers
            else -> "$text."
        }
    }

    companion object {
        private const val SHORT_PROMPT_WORDS = 4
        private const val EXTRA_FRAMES = 2
        private const val TERMINAL = ".!?…"
        private const val WEAK = ",;:-–—"
        private const val CLOSERS = "\"'”’)]»"

        // Android's ICU regex rejects the (?U) flag that the JVM accepts; \p{Z} adds the no-break spaces on the JVM.
        private val WHITESPACE = Regex("[\\s\\p{Z}]+")
        private val STRAY_AFTER_END = Regex("([.!?…])\\s*[,;:]")
    }
}
