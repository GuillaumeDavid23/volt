package fr.hexoria.volt.ev.toll

/**
 * Turns the toll booths a route passes, in driving order and named as the map names them, into tariff passages.
 * Conservative: a booth is used only when its name designates exactly one station of the loaded grids; anything else
 * leaves the route [Match.complete] false, and the toll stays « prix inconnu ». Never a guess between « BEAUNE NORD »
 * and « BEAUNE SUD ».
 */
object TollMatcher {
    data class Match(val passages: List<TollPassage>, val unmatched: List<String>) {
        /** Every booth was recognised and every closed-system entry found its exit. */
        val complete: Boolean get() = unmatched.isEmpty()
    }

    private data class Station(val table: TollTariffTable, val id: String)

    fun match(booths: List<String>, tables: List<TollTariffTable>): Match {
        val index = HashMap<String, MutableList<Station>>()
        for (t in tables) {
            for (id in t.stations) index.getOrPut(TollTariffFile.normalize(id)) { mutableListOf() } += Station(t, id)
        }
        val passages = ArrayList<TollPassage>()
        val unmatched = ArrayList<String>()
        var entry: Station? = null
        // The map often has several nodes for one booth (both carriageways, lanes): one passage, not entry and exit.
        val distinct = booths.filterIndexed { i, name -> i == 0 || key(name) != key(booths[i - 1]) }
        for (name in distinct) {
            val station = resolve(name, index)
            when {
                station == null -> unmatched += name

                station.table.isOpenBarrier(station.id) -> passages += TollPassage(station.table.network, station.id)

                entry == null -> entry = station

                entry.table.network != station.table.network -> {
                    // Left one network without an exit and entered another: the first stretch cannot be priced.
                    unmatched += entry.id
                    entry = station
                }

                else -> {
                    passages += TollPassage(station.table.network, entry.id, station.id)
                    entry = null
                }
            }
        }
        entry?.let { unmatched += it.id }
        return Match(passages, unmatched)
    }

    private fun resolve(name: String, index: Map<String, List<Station>>): Station? {
        val key = key(name)
        // Same station name in several networks (or years of one network) of different networks: ambiguous.
        val hits = index[key].orEmpty().distinctBy { it.table.network to it.id }
        return hits.singleOrNull()
    }

    private fun key(name: String) = PREFIXES.fold(TollTariffFile.normalize(name)) { n, p -> n.removePrefix(p) }.trim()

    /** Map names often add « Péage de », « Péage du », « Gare de péage d' », « Barrière de péage de ». */
    private val PREFIXES = listOf("gare de peage ", "barriere de peage ", "peage ", "gare ")
        .flatMap { p -> listOf("de la ", "de l ", "des ", "du ", "de ", "d ").map { p + it } }
}
