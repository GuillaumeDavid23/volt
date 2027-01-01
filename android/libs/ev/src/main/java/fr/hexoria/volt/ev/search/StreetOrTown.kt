package fr.hexoria.volt.ev.search

/**
 * A town's name at the end of a query is a street named after it when a street word comes just before it: « rue
 * Saint-Gilles » or « avenue de Lyon » ask for the street, not for the town, whose map need not be offered.
 */
object StreetOrTown {
    private val STREET_WORDS = setOf(
        "rue", "avenue", "av", "boulevard", "bd", "bld", "chemin", "place", "pl", "allee", "allees", "impasse",
        "quai", "route", "rte", "cours", "square", "passage", "sentier", "voie", "rond", "point", "esplanade",
        "promenade", "faubourg", "fbg", "parvis", "ruelle", "venelle", "cite", "residence", "lotissement",
    )
    private val LINK_WORDS = setOf("de", "du", "des", "d", "la", "le", "les", "l")

    /** [town] is the end of [query] and a street word comes just before it, articles aside. */
    fun namesAStreet(query: String, town: String): Boolean {
        val q = words(query)
        val t = words(town)
        if (t.isEmpty() || q.size <= t.size || q.takeLast(t.size) != t) return false
        val before = q.dropLast(t.size).dropLastWhile { it in LINK_WORDS }
        return before.lastOrNull() in STREET_WORDS
    }

    private fun words(s: String) = SearchDedup.fold(s).split(' ').filter { it.isNotEmpty() }
}
