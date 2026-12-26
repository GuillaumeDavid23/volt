package fr.hexoria.volt.app.search

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.BuildConfig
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
    private val tick = Runnable { if (stable.tick()) onShown(stable.shown) }
    private var touching = false
    private var scrolling = false
    private var batch = 0

    /** Generation of the running search, to give back with its online results. */
    var generation = 0L
        private set

    /** A new search of [query] starts; the rows whose keys are in [keep] (still shown after narrowing) may stay. */
    fun start(keep: Set<String>, query: String) {
        main.removeCallbacks(tick)
        batch = 0
        stable.start(++generation, query) { it.key in keep }
    }

    /** The engine's current results for the running search; [last] when it ended. */
    fun local(results: Array<SearchResult>, last: Boolean) {
        val rows = rows(results, ResultSource.LOCAL)
        val changed = stable.onLocal(generation, rows, now(), last)
        if (BuildConfig.DEBUG) {
            // One line a batch, to tell a batch that came before a touch from one that came after (debug builds).
            Log.d(
                TAG,
                "search $generation batch ${++batch} last=$last touched=${stable.touched} seen=${stable.seen} " +
                    "changed=$changed got=${keys(rows)} shown=${keys(stable.shown)}",
            )
        }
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
        if (stable.onOnline(generation, rows(results, ResultSource.ONLINE))) onShown(stable.shown)
    }

    /** The finger is on the list. Released after the click it may start, so the tapped row cannot change first. */
    fun touch(down: Boolean) {
        touching = down
        if (down) stable.hold(true) else main.post { release() }
    }

    /** The last row index on screen, told while the list is touched or scrolled. */
    fun seen(lastVisible: Int) = stable.seen(lastVisible)

    /** The list is dragged or still flinging. */
    fun scroll(moving: Boolean) {
        scrolling = moving
        if (moving) stable.hold(true) else release()
    }

    private fun release() {
        if (!touching && !scrolling && stable.hold(false)) onShown(stable.shown)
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
        private const val TAG = "VoltSearchList"
        private const val LOGGED = 40

        private fun keys(rows: List<ResultRow<SearchResult>>) = rows.take(LOGGED).joinToString { it.key }

        private fun rows(results: Array<SearchResult>, source: ResultSource) = results.map {
            ResultRow(key(it), it.name.orEmpty(), it.lat, it.lon, source, it)
        }
    }
}
