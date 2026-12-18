package fr.hexoria.volt.ev.search

import java.text.Normalizer
import java.util.Locale

/**
 * Suggests a shorter query when a search finds nothing.
 *
 * People type the name they remember ("My Kebab House", "chez Maya"), while OpenStreetMap often holds a
 * slightly different one ("Le Royal Kébab", "Chez Maya"). Words that rarely belong to the stored name, or
 * that the offline engine cannot match because they are too short to tolerate a typo, are dropped so that
 * the remaining words can still find the place.
 */
object SearchQueryRelaxer {
    /** Words dropped from a query that found nothing. Compared without accents, lower case. */
    private val GENERIC_WORDS = setOf(
        // French articles and prepositions.
        "le", "la", "les", "l", "un", "une", "des", "du", "de", "d", "au", "aux", "chez", "et",
        // English words common in shop names.
        "the", "my", "house", "and", "of", "shop", "store",
    )

    private const val MIN_WORD_LENGTH = 3

    /**
     * Returns the relaxed query, or null when there is nothing left to drop or nothing would remain.
     * Numbers are kept: they are house numbers or part of a name.
     */
    @JvmStatic
    fun relax(query: String): String? {
        val words = query.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.size < 2) return null
        val kept = words.filter { keep(it) }
        if (kept.isEmpty() || kept.size == words.size) return null
        return kept.joinToString(" ")
    }

    private fun keep(word: String): Boolean {
        if (word.any(Char::isDigit)) return true
        val plain = fold(word).trim('\'', '’', '-', '.', ',')
        return plain.length >= MIN_WORD_LENGTH && plain !in GENERIC_WORDS
    }

    private fun fold(word: String): String = Normalizer.normalize(word, Normalizer.Form.NFD)
        .replace(DIACRITICS, "")
        .lowercase(Locale.ROOT)

    private val WHITESPACE = Regex("\\s+")
    private val DIACRITICS = Regex("\\p{Mn}+")
}
