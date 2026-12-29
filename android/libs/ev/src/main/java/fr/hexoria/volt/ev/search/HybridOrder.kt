package fr.hexoria.volt.ev.search

/**
 * Order of the hybrid list (docs/volt/ONLINE_SEARCH.md): relevance before provenance, without touching the local
 * engine's order. An online row named exactly as typed, or with every word typed, goes before the first local row
 * named less so; the other online rows follow the local ones.
 */
object HybridOrder {
    private const val EXACT = 0
    private const val ALL_WORDS = 1
    private const val OTHER = 2

    /** How well [name] says [query]: the whole text, every word (the last one begun), or less. */
    fun tier(query: String, name: String): Int {
        val q = words(query)
        val n = words(name)
        return when {
            q.isEmpty() -> OTHER
            n == q -> EXACT
            q.dropLast(1).all { it in n } && n.any { it.startsWith(q.last()) } -> ALL_WORDS
            else -> OTHER
        }
    }

    fun <T> merge(query: String, local: List<ResultRow<T>>, online: List<ResultRow<T>>): List<ResultRow<T>> {
        val rows = local.toMutableList()
        val tiers = local.map { tier(query, it.name) }.toMutableList()
        val rest = mutableListOf<ResultRow<T>>()
        for (o in online) {
            val t = tier(query, o.name)
            if (t == OTHER) {
                rest += o
                continue
            }
            // Before the first local row named less well; after the online rows already put there.
            val at = rows.indices.firstOrNull { rows[it].source == ResultSource.LOCAL && tiers[it] > t } ?: rows.size
            rows.add(at, o)
            tiers.add(at, t)
        }
        return rows + rest
    }

    private fun words(s: String) = SearchDedup.fold(s).split(' ').filter { it.isNotEmpty() }
}
