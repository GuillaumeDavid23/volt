package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.places.ShortcutKind

/**
 * Drivers dictate a sentence ("emmène-moi à Chartres", "trouve une borne près d'ici"), the search needs the place
 * alone.
 */
object SpokenDestination {
    private val ORDERS = listOf(
        // The article of "au", "à la"... may belong to the name, and the search does not need it.
        "(?:(?:va|vas|aller|allons|allez|je veux aller|je voudrais aller|on va|conduis[- ]moi|emm[eè]ne[- ]moi|" +
            "emmenez[- ]moi|navigue|naviguer|itin[eé]raire|direction) " +
            "(?:jusqu'(?:à|au|aux) |à |au |aux |chez |vers |pour ))",
        "(?:(?:navigate|drive|take me|go|directions|bring me) to )",
    )
    private val ORDER = regex("^(?:${ORDERS.joinToString("|")})")

    // "Cherche Midi" is a street and a theatre.
    private val FIND = regex(
        "^(?:trouve(?:r|z)?(?:[- ]moi)?|(?:je )?cherche(?:r|z)?(?:[- ]moi)?(?! midi)|montre[- ]moi|où (?:est|sont)|" +
            "find(?: me)?|search for|look for|show me|where is) ",
    )
    private val ARTICLE = regex("^(?:une|un|des|an|a|the) ")
    private val NEARBY = regex(
        " (?:(?:(?:la|le|les) )?plus proches?(?: d'ici| de moi)?|(?:tout )?pr[eè]s (?:d'ici|de moi)|[aà] proximité|" +
            "autour (?:d'ici|de moi)|dans le coin|nearby|near me|around here)$",
    )

    /** What drivers call these places, and the words the search knows. */
    private val CATEGORIES = listOf(
        regex("(?:(?:la|le|les) )?(?:bornes?|chargeurs?)(?: électriques?| de recharge)?(?: rapides?)?") to
            "borne de recharge",
        regex("(?:(?:la|les|l') ?)?(?:stations?(?:[- ]services?| essence)|essence|pompes? à essence)") to
            "station-service",
    )

    private const val GO = "(?:va|vas|aller|on va|je veux aller|je voudrais aller|conduis[- ]moi|emm[eè]ne[- ]moi|" +
        "emmenez[- ]moi|ram[eè]ne[- ]moi|navigue|naviguer|itin[eé]raire|direction|on rentre|rentrer?|retour(?:ner)?|" +
        "navigate|drive(?: me)?|take me|bring me|go)"
    private const val TO =
        "(?:à la|à mon|à|au|vers la|vers le|vers mon|vers|pour la|pour le|pour|jusqu'à la|jusqu'au|to)"
    private val HOME = regex("(?:$GO )?(?:(?:$TO )?(?:(?:la|ma|mon|my) )?(?:maison|domicile|home)|chez (?:moi|nous))")
    private val WORK =
        regex("(?:$GO )?(?:$TO )?(?:(?:le|mon|my) )?(?:travail|boulot|bureau|work)")

    /** @return [spoken] without the words around its place, or [spoken] itself when nothing else would be left. */
    fun placeIn(spoken: String): String {
        val text = clean(spoken)
        val place = text.without(ORDER)
        val wanted = place.without(FIND).without(NEARBY)
        if (wanted == place) return if (place == text) spoken else place
        val name = wanted.without(ARTICLE)
        return CATEGORIES.firstOrNull { (words, _) -> words.matches(name) }?.second ?: name
    }

    /** Home or Work when [spoken] names only that ("emmène-moi à la maison"), else null. */
    fun shortcutIn(spoken: String): ShortcutKind? {
        val text = clean(spoken)
        return when {
            HOME.matches(text) -> ShortcutKind.HOME
            WORK.matches(text) -> ShortcutKind.WORK
            else -> null
        }
    }

    private fun clean(spoken: String) = spoken.trim().replace('\u2019', '\'')

    private fun String.without(words: Regex): String = replaceFirst(words, "").trim().ifEmpty { this }

    // The flag covers accented capitals too: on Android the regular expressions always follow Unicode.
    private fun regex(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
}
