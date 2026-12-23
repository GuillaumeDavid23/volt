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
 * - Once a row has been shown in the first [pinned] places for [settleMs], it keeps its place for this search;
 *   better results found later go below it.
 * - Online results go after the local ones (their scores are not comparable), without the ones the list
 *   already has (SearchDedup), and only fill the list: they never move a local row.
 * - While the finger is on the list ([hold]), nothing changes; the latest state is applied on release.
 * - [rowAt] gives the row that is shown, never what an index means in a newer batch.
 */
class StableResults<T>(
    private val pinned: Int = PINNED,
    private val firstHoldMs: Long = FIRST_HOLD_MS,
    private val settleMs: Long = SETTLE_MS,
) {
    private var generation = -1L
    private var local: List<ResultRow<T>> = emptyList()
    private var online: List<ResultRow<T>> = emptyList()
    private var firstBatchAtMs = -1L
    private var held = false
    private var pending = false
    private var finished = false

    /** Rows as shown now. */
    var shown: List<ResultRow<T>> = emptyList()
        private set

    /** When each shown key first appeared at its place (for pinning). */
    private val shownSince = HashMap<String, Long>()

    /** A new search; rows of an older one are ignored from now on. [keep] rows may stay (text narrowed). */
    fun start(generation: Long, keep: (ResultRow<T>) -> Boolean = { false }) {
        this.generation = generation
        local = emptyList()
        online = emptyList()
        firstBatchAtMs = -1
        pending = false
        finished = false
        shown = shown.filter(keep)
        shownSince.keys.retainAll(shown.map { it.key }.toSet())
    }

    /** A local batch (the whole current list of the engine). Returns true when [shown] changed. */
    fun onLocal(generation: Long, rows: List<ResultRow<T>>, nowMs: Long, last: Boolean): Boolean {
        if (generation != this.generation) return false
        local = distinct(rows)
        if (last) finished = true
        if (firstBatchAtMs < 0) firstBatchAtMs = nowMs
        if (!last && shownSince.isEmpty() && nowMs - firstBatchAtMs < firstHoldMs) {
            pending = true
            return false
        }
        return publish(nowMs)
    }

    /** Called by the timer of the first hold, or when the user stops touching. */
    fun tick(nowMs: Long): Boolean = if (pending) publish(nowMs) else false

    /** Online results of [generation], after the local ones. */
    fun onOnline(generation: Long, rows: List<ResultRow<T>>, nowMs: Long): Boolean {
        if (generation != this.generation) return false
        online = rows
        return publish(nowMs)
    }

    /** The finger is on the list (true) or left it (false). */
    fun hold(down: Boolean, nowMs: Long): Boolean {
        held = down
        return if (!down && pending) publish(nowMs) else false
    }

    /** The row shown at [index] now, or null. */
    fun rowAt(index: Int): ResultRow<T>? = shown.getOrNull(index)

    private fun publish(nowMs: Long): Boolean {
        if (held) {
            pending = true
            return false
        }
        pending = false
        val known = local.map { LocalPoint(it.name, it.lat, it.lon) }
        val extra = online.filter { o ->
            local.none { it.key == o.key } && known.none { SearchDedup.same(LocalPoint(o.name, o.lat, o.lon), it) }
        }
        val found = distinct(local + extra)
        return if (finished) publishFinal(found, nowMs) else publishAppending(found, nowMs)
    }

    /**
     * Rows settled in the first places keep them, with their newest data, or with the row of the same place that
     * the engine now gives instead (a Places commune merged into the map's town); the others follow in order.
     */
    private fun publishFinal(found: List<ResultRow<T>>, nowMs: Long): Boolean {
        val used = HashSet<String>()
        val kept = ArrayList<ResultRow<T>?>(pinned)
        for (i in 0 until minOf(pinned, shown.size)) {
            val r = shown[i]
            val since = shownSince[r.key]
            kept += if (since != null && nowMs - since >= settleMs) counterpart(r, found, used) else null
        }
        val rest = found.filter { it.key !in used }.iterator()
        val next = ArrayList<ResultRow<T>>(found.size)
        for (r in kept) {
            if (r != null) {
                next += r
            } else if (rest.hasNext()) {
                next += rest.next()
            }
        }
        rest.forEachRemaining { next += it }
        return show(next, nowMs)
    }

    /**
     * Until the engine's last batch, the rows it confirms keep their order (with their newest data) and new rows
     * come below them. Rows of the shorter text it does not give (yet) go below the new ones; an empty batch changes
     * nothing, so the list never blanks.
     */
    private fun publishAppending(found: List<ResultRow<T>>, nowMs: Long): Boolean {
        if (found.isEmpty()) return false
        val used = HashSet<String>()
        val confirmed = ArrayList<ResultRow<T>>()
        val unconfirmed = ArrayList<ResultRow<T>>()
        for (r in shown) {
            val c = counterpart(r, found, used)
            if (c != null) confirmed += c else unconfirmed += r
        }
        return show(confirmed + found.filter { it.key !in used } + unconfirmed, nowMs)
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
            ?: return null
        used += c.key
        // The place keeps the time it has been shown, whichever row now stands for it.
        shownSince[row.key]?.let { since -> shownSince.putIfAbsent(c.key, since) }
        return c
    }

    /**
     * A town's point differs between Places (commune centre) and the map (place node) by a few hundred metres, more
     * than [SearchDedup.same] allows. The one row of the same name within [NAMESAKE_M] stands for it; with two or more
     * (two shops of a chain), none does, so two places are never taken for one.
     */
    private fun onlyNamesake(
        row: ResultRow<T>,
        found: List<ResultRow<T>>,
        used: Set<String>,
        shownKeys: Set<String>,
    ): ResultRow<T>? {
        val name = SearchDedup.fold(row.name)
        val near = found.filter {
            SearchDedup.fold(it.name) == name && SearchDedup.distanceM(it.lat, it.lon, row.lat, row.lon) <= NAMESAKE_M
        }
        val only = near.singleOrNull() ?: return null
        return only.takeIf { it.key !in used && it.key !in shownKeys }
    }

    private fun show(next: List<ResultRow<T>>, nowMs: Long): Boolean {
        val changed = next != shown
        shown = next
        val present = next.map { it.key }.toSet()
        shownSince.keys.retainAll(present)
        for (r in next) shownSince.getOrPut(r.key) { nowMs }
        return changed
    }

    private fun distinct(rows: List<ResultRow<T>>): List<ResultRow<T>> {
        val seen = HashSet<String>()
        return rows.filter { seen.add(it.key) }
    }

    companion object {
        const val PINNED = 3
        const val FIRST_HOLD_MS = 120L
        const val SETTLE_MS = 300L
        const val NAMESAKE_M = 1_000.0
    }
}
