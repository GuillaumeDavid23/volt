package fr.hexoria.volt.ev.voice

/**
 * Prepares French navigation text for a neural voice: expands OpenStreetMap abbreviations,
 * fixes awkward Organic Maps phrasings and applies pronunciation overrides for place names
 * that espeak-ng reads wrong (Metz, Auxerre, liaison in Saint-Antoine...). A respelling cannot fix
 * every name (Rueil): those need a phoneme lexicon, see docs/volt/VOICE.md.
 *
 * Overrides replace whole words only and keep the original casing of the rest of the phrase.
 */
class FrenchSpeechNormalizer(private val overrides: Map<String, String> = DEFAULT_OVERRIDES) {
    fun normalize(text: String): String {
        var t = text.replace(' ', ' ').replace('’', '\'')
        for ((regex, replacement) in REWRITES) t = regex.replace(t, replacement)
        t = SAINT_LIAISON.replace(t) { "Sain-T" + it.groupValues[1].lowercase() }
        for ((word, spoken) in overrides) {
            t = Regex("(?<![\\p{L}-])${Regex.escape(word)}(?![\\p{L}-])", RegexOption.IGNORE_CASE).replace(t, spoken)
        }
        t = t.replace(Regex("\\s+"), " ").trim()
        if (t.isNotEmpty() && t.last() !in ".!?") t += "."
        return t
    }

    companion object {
        private val REWRITES = listOf(
            Regex("\\bun virgule cinq kilomètres?\\b") to "un kilomètre et demi",
            Regex("\\bdeux virgule cinq kilomètres\\b") to "deux kilomètres et demi",
            Regex("\\b(\\d+)\\s?%") to "$1 pour cent",
            Regex("\\b(\\d+)\\s?km\\b") to "$1 kilomètres",
            Regex("\\bBd\\.? ") to "boulevard ",
            Regex("\\bAv\\. ") to "avenue ",
            Regex("\\bPl\\. ") to "place ",
            Regex("\\bSt-") to "Saint-",
            Regex("\\bSte-") to "Sainte-",
            Regex("\\bGal ") to "Général ",
        )

        // espeak-ng drops the liaison in "Saint-Antoine", "Saint-Étienne": spell it out.
        private val SAINT_LIAISON = Regex("\\bSaint-([AEIOUYÉÈaeiouyéè])")

        /** Spellings that make espeak-ng based voices say the name the French way. */
        val DEFAULT_OVERRIDES = mapOf(
            "Metz" to "Messe",
            "Auxerre" to "Ausserre",
            "Tailly" to "Taillis",
        )
    }
}
