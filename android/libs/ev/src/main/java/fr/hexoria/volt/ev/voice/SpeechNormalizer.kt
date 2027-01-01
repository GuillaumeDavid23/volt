package fr.hexoria.volt.ev.voice

/**
 * Prepares navigation text for a voice. Language rules (abbreviations, units, Organic Maps phrasing)
 * apply to every engine; respellings are tied to one [Phonemizer] because they fix that front end's
 * mistakes and could break another one (Google TTS already says "Metz" right).
 *
 * Bump [VERSION] whenever an output can change: it is part of the audio cache key.
 */
class SpeechNormalizer(private val language: String, private val phonemizer: Phonemizer) {
    fun normalize(text: String): String {
        var t = text.replace(' ', ' ').replace('’', '\'')
        if (language.startsWith("fr")) {
            for ((regex, replacement) in FR_REWRITES) t = regex.replace(t, replacement)
            t = when (phonemizer) {
                Phonemizer.ESPEAK_NG -> SAINT_LIAISON.replace(respell(t, ESPEAK_FR_RESPELLINGS)) {
                    "Sain-T" + it.groupValues[1].lowercase()
                }

                Phonemizer.POCKET_TTS -> respell(t, POCKET_FR_RESPELLINGS)

                Phonemizer.SYSTEM_ENGINE -> t
            }
        }
        t = t.replace(Regex("\\s+"), " ").trim()
        if (t.isNotEmpty() && t.last() !in ".!?") t += "."
        return t
    }

    private fun respell(text: String, respellings: Map<String, String>): String {
        var t = text
        for ((word, spoken) in respellings) {
            t = Regex("(?<!\\p{L})${Regex.escape(word)}(?!\\p{L})", RegexOption.IGNORE_CASE).replace(t, spoken)
        }
        return t
    }

    companion object {
        const val VERSION = 5

        private val FR_REWRITES = listOf(
            Regex("\\bun virgule cinq kilomètres?\\b") to "un kilomètre et demi",
            Regex("\\bdeux virgule cinq kilomètres\\b") to "deux kilomètres et demi",
            Regex("\\b(\\d+)\\s?%") to "$1 pour cent",
            Regex("\\b(\\d+)\\s?km\\b") to "$1 kilomètres",
            // Road signs: "l'A 29; direction St Georges s/ Loire".
            Regex(" ?;") to ",",
            Regex("\\bs/ ?") to "sur ",
            Regex("\\bSt (?=\\p{Lu})") to "Saint ",
            Regex("\\bBd\\.? ") to "boulevard ",
            Regex("\\bAv\\. ") to "avenue ",
            Regex("\\bPl\\. ") to "place ",
            Regex("\\bSt-") to "Saint-",
            Regex("\\bSte-") to "Sainte-",
            Regex("\\bGal ") to "Général ",
        )

        // espeak-ng 1.51 drops the liaison in "Saint-Antoine", "Saint-Omer".
        private val SAINT_LIAISON = Regex("\\bSaint-([AEIOUYÉÈaeiouyéè])")

        /** Checked one by one with `espeak-ng -v fr-fr --ipa` (docs/volt/VOICE.md). */
        val ESPEAK_FR_RESPELLINGS = mapOf(
            "Metz" to "Messe",
            "Auxerre" to "Ausserre",
            "Tailly" to "Taillis",
            // Hauts-de-France: espeak-ng reads several Flemish names as English.
            "Tourcoing" to "Tourquoin",
            "Steenvoorde" to "Stènevorde",
            "Wambrechies" to "Ouambreuchi",
            "Hondschoote" to "Hondscote",
            "Hellemmes" to "Hellème",
            "Lens" to "Lance",
            "Saint-Omer" to "Saint-Omère",
        )

        /** VoltNav Natural, each one compared by transcription over several draws (docs/volt/VOICE.md). */
        val POCKET_FR_RESPELLINGS = mapOf("Yvetot" to "Yveto")
    }
}
