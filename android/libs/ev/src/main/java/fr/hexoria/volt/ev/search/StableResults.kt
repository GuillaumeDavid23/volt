package fr.hexoria.volt.ev.search

/** Where a result comes from. The list shows no difference: one list, one order, one look. */
enum class ResultSource {
    LOCAL,
    ONLINE,
}

/**
 * One row of the search list. [key] is stable for the same place across batches and sources (feature id, place
 * sid, or name and position), so that a row the user sees is never replaced by another under the same position.
 */
data class ResultRow<T>(
    val key: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val source: ResultSource,
    val payload: T,
)

/**
 * The single, stable search list (docs/volt/places/HYBRID_SEARCH.md §5): local batches as the engine refines them,
 * then online results, merged without visible jumps. Pure Kotlin, shared with the iPhone app.
 *
 * Rules:
 * - A batch of an older search ([generation]) is ignored, local or online.
 * - The first batch is held at most [firstHoldMs] for the engine's next one, then shown.
 * - Until the engine's last batch, shown rows do not move nor go: new rows come below them. The last batch gives
 *   the engine's order, once: the place asked for comes first even when it arrives after other rows (the town
 *   « abbeville » comes with the maps, after the packs' shops; pinning the first rows put it 4th, 23/12). Once the
 *   user touched or scrolled the list during the search, the last batch only adds below: rows being read stay.
 * - Online results come without the ones the list already has (SearchDedup). Their arrival never moves a shown
 *   row: before the engine's last batch and after it, they come below. Only the single reorder of the last batch
 *   places them by relevance: one named as typed goes before the first local row named less so ([HybridOrder]),
 *   the others follow the local ones, and local rows keep their order among themselves.
 * - While the finger is on the list ([hold]), nothing changes; the latest state is applied on release.
 * - [rowAt] gives the row that is shown, never what an index means in a newer batch.
 */
class StableResults<T>(private val firstHoldMs: Long = FIRST_HOLD_MS) {
    private var generation = -1L
    private var local: List<ResultRow<T>> = emptyList()
    private var online: List<ResultRow<T>> = emptyList()
    private var firstBatchAtMs = -1L
    private var held = false
    private var pending = false
    private var finished = false

    /** The last local batch was shown in its final order: later online rows only come below. */
    private var finalShown = false

    /** The user touched or scrolled the list during this search: its last batch no longer reorders it. */
    var touched = false
        private set

    /** The last row index the user could see while touching the list; -1 when not told (all shown rows count). */
    var seen = -1
        private set

    /**
     * The list shows rows up to [lastVisible] (index in [shown]) while touched or scrolled. Only the rows the user
     * could see, and [SEEN_MARGIN] more, stay in place; the rows below follow the engine's order.
     */
    fun seen(lastVisible: Int) {
        if (lastVisible >= 0) seen = maxOf(seen, lastVisible)
    }

    /** The words typed: every row found shares them, so they never tell that two rows are one place. */
    private var queryWords = emptySet<String>()
    private var queryText = ""
    private var narrow: ((ResultRow<T>) -> Boolean)? = null

    /** Rows as shown now. */
    var shown: List<ResultRow<T>> = emptyList()
        private set

    /**
     * A new search; rows of an older one are ignored from now on. [keep] rows may stay (text narrowed). With the
     * finger on the list, the others go only on release, so a row is never taken from under it.
     */
    fun start(generation: Long, query: String = "", keep: (ResultRow<T>) -> Boolean = { false }) {
        this.generation = generation
        queryWords = SearchDedup.fold(query).split(' ').filter { it.isNotEmpty() }.toSet()
        queryText = query
        local = emptyList()
        online = emptyList()
        firstBatchAtMs = -1
        finished = false
        finalShown = false
        touched = held
        if (!held) seen = -1
        if (held) {
            val before = narrow
            narrow = if (before == null) keep else { r -> before(r) && keep(r) }
            pending = true
        } else {
            pending = false
            narrow = null
            shown = shown.filter(keep)
        }
    }

    /** A local batch (the whole current list of the engine). Returns true when [shown] changed. */
    fun onLocal(generation: Long, rows: List<ResultRow<T>>, nowMs: Long, last: Boolean): Boolean {
        if (generation != this.generation) return false
        local = distinct(rows)
        if (last) finished = true
        if (firstBatchAtMs < 0) firstBatchAtMs = nowMs
        if (!last && shown.isEmpty() && nowMs - firstBatchAtMs < firstHoldMs) {
            pending = true
            return false
        }
        return publish()
    }

    /** Called by the timer of the first hold, or when the user stops touching. */
    fun tick(): Boolean = if (pending) publish() else false

    /** Online results of [generation], after the local ones. */
    fun onOnline(generation: Long, rows: List<ResultRow<T>>): Boolean {
        if (generation != this.generation) return false
        online = rows
        return publish()
    }

    /** The finger is on the list (true) or left it (false). */
    fun hold(down: Boolean): Boolean {
        held = down
        if (down) touched = true
        return if (!down && pending) publish() else false
    }

    /** The row shown at [index] now, or null. */
    fun rowAt(index: Int): ResultRow<T>? = shown.getOrNull(index)

    private fun publish(): Boolean {
        if (held) {
            pending = true
            return false
        }
        pending = false
        val narrowed = narrow?.let { keep ->
            narrow = null
            show(shown.filter(keep))
        } ?: false
        val known = local.map { LocalPoint(it.name, it.lat, it.lon) }
        val extra = online.filter { o ->
            local.none { it.key == o.key } && known.none { SearchDedup.same(LocalPoint(o.name, o.lat, o.lon), it) }
        }
        val found = distinct(HybridOrder.merge(queryText, local, extra))
        val published = when {
            touched || finalShown -> publishKeepingShown(found)
            !finished -> publishAppending(found)
            else -> publishFinal(found)
        }
        return published || narrowed
    }

    /** The engine's order, with the online rows named as typed among the local ones ([HybridOrder]). */
    private fun publishFinal(found: List<ResultRow<T>>): Boolean {
        finalShown = true
        return show(found)
    }

    /**
     * Any batch of a list the user touched: every row the user could see ([seen]) stays where it is, with its newest
     * data when the engine still gives it, or as the map's row that replaces a pack place (« Parking Saint-Leu » in
     * the place of « Parking EFFIA … St Leu »). A seen row the engine dropped with no replacement stays too. Below,
     * the engine's order: a car park 500 m away that comes in a later batch is not buried under rows 1 km away
     * nobody saw. Before the last batch, unseen rows the engine does not give (yet) stay at the end.
     */
    private fun publishKeepingShown(found: List<ResultRow<T>>): Boolean {
        val limit = if (seen < 0) shown.size else minOf(shown.size, seen + 1 + SEEN_MARGIN)
        val used = HashSet<String>()
        val kept = shown.take(limit).map { r -> counterpart(r, found, used) ?: r.also { used += it.key } }
        val below = found.filter { it.key !in used }
        val waiting = if (finished) emptyList() else shown.drop(limit).filter { r -> found.none { it.key == r.key } }
        return show(distinct(kept + below + waiting))
    }

    /**
     * Until the engine's last batch, the rows it confirms keep their order (with their newest data) and new rows
     * come below them. Rows of the shorter text it does not give (yet) go below the new ones; an empty batch changes
     * nothing, so the list never blanks.
     */
    private fun publishAppending(found: List<ResultRow<T>>): Boolean {
        if (found.isEmpty()) return false
        val used = HashSet<String>()
        val confirmed = ArrayList<ResultRow<T>>()
        val unconfirmed = ArrayList<ResultRow<T>>()
        for (r in shown) {
            val c = counterpart(r, found, used)
            if (c != null) confirmed += c else unconfirmed += r
        }
        return show(confirmed + found.filter { it.key !in used } + unconfirmed)
    }

    /** The row of [found] that stands for the shown [row]: same key, else the same place under another key. */
    private fun counterpart(row: ResultRow<T>, found: List<ResultRow<T>>, used: MutableSet<String>): ResultRow<T>? {
        val shownKeys = shown.map { it.key }.toSet()
        val point = LocalPoint(row.name, row.lat, row.lon)
        val c = found.firstOrNull { it.key == row.key && it.key !in used }
            ?: found.firstOrNull {
                it.key !in used && it.key !in shownKeys && SearchDedup.same(LocalPoint(it.name, it.lat, it.lon), point)
            }
            ?: onlyNamesake(row, found, used, shownKeys)
            ?: renamed(row, found, used, shownKeys)
            ?: return null
        used += c.key
        return c
    }

    /**
     * A town's point differs between Places (commune centre) and the map (place node) by a few hundred metres, more
     * than [SearchDedup.same] allows. The one row of the same name within [NAMESAKE_M] stands for it. With another row
     * of that name within [NAMESAKE_AMBIGUOUS_M] (two shops of a chain, or a station named after its town next to the
     * town's own row, farther away), none does, so two places are never taken for one.
     */
    private fun onlyNamesake(
        row: ResultRow<T>,
        found: List<ResultRow<T>>,
        used: Set<String>,
        shownKeys: Set<String>,
    ): ResultRow<T>? {
        val name = SearchDedup.fold(row.name)
        val namesakes = found.filter {
            SearchDedup.fold(it.name) == name &&
                SearchDedup.distanceM(it.lat, it.lon, row.lat, row.lon) <= NAMESAKE_AMBIGUOUS_M
        }
        val only = namesakes.singleOrNull() ?: return null
        if (SearchDedup.distanceM(only.lat, only.lon, row.lat, row.lon) > NAMESAKE_M) return null
        return only.takeIf { it.key !in used && it.key !in shownKeys }
    }

    /**
     * A shown row the batch no longer gives, replaced by the engine with the map's row of the same place under another
     * name and key ([SearchDedup.samePlaceRenamed]): « Parking EFFIA … St Leu » becomes « Parking Saint-Leu ». The one
     * new row that matches takes its place; with two, none does.
     */
    private fun renamed(
        row: ResultRow<T>,
        found: List<ResultRow<T>>,
        used: Set<String>,
        shownKeys: Set<String>,
    ): ResultRow<T>? {
        if (found.any { it.key == row.key }) return null
        val point = LocalPoint(row.name, row.lat, row.lon)
        return found.filter {
            it.key !in used && it.key !in shownKeys &&
                SearchDedup.samePlaceRenamed(LocalPoint(it.name, it.lat, it.lon), point, queryWords)
        }.singleOrNull()
    }

    private fun show(next: List<ResultRow<T>>): Boolean {
        val changed = next != shown
        shown = next
        return changed
    }

    private fun distinct(rows: List<ResultRow<T>>): List<ResultRow<T>> {
        val seen = HashSet<String>()
        return rows.filter { seen.add(it.key) }
    }

    companion object {
        const val FIRST_HOLD_MS = 120L
        const val NAMESAKE_M = 1_000.0
        const val NAMESAKE_AMBIGUOUS_M = 5_000.0
        const val SEEN_MARGIN = 1
    }
}
