package fr.hexoria.volt.ev.search

import java.text.Normalizer

/**
 * Instant feedback while typing: the results shown for "carref" are narrowed on the device to those still answering
 * "carrefour m" until the engine's own results arrive. Nothing is reordered and nothing is added, so the list only
 * loses rows that no longer fit: no flicker, no jump in the ranking. The engine stays the judge (typing errors,
 * synonyms): this only hides rows, and never empties the list.
 */
object SearchRefine {
    /** Minimum letters before the engine is asked: one letter shows the history and favourites instead. */
    const val MIN_ENGINE_CHARS = 2

    const val DEBOUNCE_MS = 200L

    /** Longer pause after a one-letter word that follows others ("carrefour m"): the costliest search to run. */
    const val SHORT_LAST_WORD_DEBOUNCE_MS = 400L

    /**
     * Pause after a keystroke before asking the engine. A last word of one letter after others is a prefix of
     * thousands of words: measured on the desktop engine at p95 1.3 s against 0.4 s for 3 letters and more. The
     * list narrowed on the device answers meanwhile, and the next letter usually comes before the pause ends.
     */
    @JvmStatic
    fun debounceMs(query: String): Long {
        val words = tokens(query)
        return if (words.size >= 2 && words.last().length == 1 && !query.last().isWhitespace()) {
            SHORT_LAST_WORD_DEBOUNCE_MS
        } else {
            DEBOUNCE_MS
        }
    }

    /** Letters and digits typed, spaces and punctuation aside ("A1" = 2, "l'" = 1). */
    @JvmStatic
    fun significantChars(query: String): Int = query.count { it.isLetterOrDigit() }

    /**
     * Whether a result found for an earlier text still answers [query]: every word typed begins a word of its
     * [texts] (name, type, address), accents and case aside.
     */
    @JvmStatic
    fun stillMatches(query: String, texts: List<String?>): Boolean {
        val words = tokens(query)
        if (words.isEmpty()) return true
        val textWords = texts.filterNotNull().flatMap { tokens(it) }
        return words.all { w -> textWords.any { it.startsWith(w) } }
    }

    /**
     * Positions of [rows] to keep for [query], or null to keep the list as it is (all still match, or none would:
     * an empty list while the engine works reads as « no result »).
     */
    @JvmStatic
    fun keep(query: String, rows: List<List<String?>>): IntArray? {
        val kept = rows.indices.filter { stillMatches(query, rows[it]) }
        return if (kept.isEmpty() || kept.size == rows.size) null else kept.toIntArray()
    }

    internal fun tokens(s: String): List<String> {
        val folded = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()
        return folded.split(SEPARATORS).filter { it.isNotEmpty() }
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
}
