package fr.hexoria.volt.app.search

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.organicmaps.sdk.search.SearchResult
import fr.hexoria.volt.ev.search.ResultRow
import fr.hexoria.volt.ev.search.ResultSource
import fr.hexoria.volt.ev.search.SearchDedup
import fr.hexoria.volt.ev.search.StableResults

/**
 * The search screen's single list (docs/volt/places/SEARCH_STABLE_LIST.md): feeds the engine's batches and the online
 * complement to [StableResults] and hands the rows to show to [onShown]. Main thread only.
 */
class VoltSearchList(private val onShown: (List<ResultRow<SearchResult>>) -> Unit) {
    private val stable = StableResults<SearchResult>()
    private val main = Handler(Looper.getMainLooper())
    private val tick = Runnable { if (stable.tick(now())) onShown(stable.shown) }
    private var touching = false
    private var scrolling = false

    /** Generation of the running search, to give back with its online results. */
    var generation = 0L
        private set

    /** A new search starts; the rows whose keys are in [keep] (still shown after narrowing) may stay. */
    fun start(keep: Set<String>) {
        main.removeCallbacks(tick)
        stable.start(++generation) { it.key in keep }
    }

    /** The engine's current results for the running search; [last] when it ended. */
    fun local(results: Array<SearchResult>, last: Boolean) {
        val changed = stable.onLocal(generation, rows(results, ResultSource.LOCAL), now(), last)
        if (changed) {
            main.removeCallbacks(tick)
            onShown(stable.shown)
        } else {
            main.removeCallbacks(tick)
            main.postDelayed(tick, StableResults.FIRST_HOLD_MS)
        }
    }

    /** Online results of the search [generation]; ignored when another search started since. */
    fun online(generation: Long, results: Array<SearchResult>) {
        if (stable.onOnline(generation, rows(results, ResultSource.ONLINE), now())) onShown(stable.shown)
    }

    /** The finger is on the list. Released after the click it may start, so the tapped row cannot change first. */
    fun touch(down: Boolean) {
        touching = down
        if (down) stable.hold(true, now()) else main.post { release() }
    }

    /** The list is dragged or still flinging. */
    fun scroll(moving: Boolean) {
        scrolling = moving
        if (moving) stable.hold(true, now()) else release()
    }

    private fun release() {
        if (!touching && !scrolling && stable.hold(false, now())) onShown(stable.shown)
    }

    private fun now() = SystemClock.uptimeMillis()

    companion object {
        /** Same text, type and place within about 10 m: the same row whatever the batch or the source. */
        @JvmStatic
        fun key(r: SearchResult): String = buildString {
            append(r.type).append('|').append(SearchDedup.fold(r.name.orEmpty())).append('|')
            append(SearchDedup.fold(r.suggestion.orEmpty())).append('|')
            append(Math.round(r.lat * KEY_PRECISION)).append(',').append(Math.round(r.lon * KEY_PRECISION))
        }

        private const val KEY_PRECISION = 10_000.0

        private fun rows(results: Array<SearchResult>, source: ResultSource) = results.map {
            ResultRow(key(it), it.name.orEmpty(), it.lat, it.lon, source, it)
        }
    }
}
