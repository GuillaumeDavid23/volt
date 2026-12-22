package fr.hexoria.volt.ev.search

/** Drivers dictate an order ("emmène-moi à Abbeville"), the search needs the place alone. */
object SpokenDestination {
    private val ORDERS = listOf(
        // The article of "au", "à la"... may belong to the name, and the search does not need it.
        "(?:(?:va|vas|aller|allons|allez|je veux aller|je voudrais aller|on va|conduis[- ]moi|emm[eè]ne[- ]moi|" +
            "emmenez[- ]moi|navigue|naviguer|itin[eé]raire|direction) " +
            "(?:jusqu'(?:à|au|aux) |à |au |aux |chez |vers |pour ))",
        "(?:(?:navigate|drive|take me|go|directions|bring me) to )",
    )
    private val ORDER = Regex("^(?:${ORDERS.joinToString("|")})", RegexOption.IGNORE_CASE)

    /** @return [spoken] without its order, or [spoken] itself when nothing else would be left. */
    fun placeIn(spoken: String): String {
        val text = spoken.trim().replace('\u2019', '\'')
        val order = ORDER.find(text) ?: return spoken
        return text.substring(order.range.last + 1).trim().ifEmpty { spoken }
    }
}
