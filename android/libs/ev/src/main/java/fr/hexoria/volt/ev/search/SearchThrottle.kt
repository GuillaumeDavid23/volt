package fr.hexoria.volt.ev.search

/**
 * FB-024: search while typing. Each keystroke used to cancel the running search and start a new one, so a
 * search never lived long enough to show results until the user stopped typing (measured on the emulator:
 * nothing for 4 to 6 s, then results 1 to 2 s after the last letter). A running search now gets at least
 * [minLifeMs] before a newer query replaces it, so results of the text typed so far appear while typing.
 */
class SearchThrottle(private val minLifeMs: Long = DEFAULT_MIN_LIFE_MS) {
    private var startedAtMs: Long? = null

    /**
     * Delay before a search for a newer query may start at [nowMs]: 0 to start now (the caller cancels the
     * running search), otherwise how long to wait for the running one.
     */
    fun delayBeforeStartMs(nowMs: Long): Long {
        val started = startedAtMs ?: return 0
        val elapsed = nowMs - started
        return if (elapsed in 0 until minLifeMs) minLifeMs - elapsed else 0
    }

    fun onSearchStarted(nowMs: Long) {
        startedAtMs = nowMs
    }

    /** The running search delivered its last results or was stopped: the next query starts at once. */
    fun onSearchEnded() {
        startedAtMs = null
    }

    companion object {
        const val DEFAULT_MIN_LIFE_MS = 800L
    }
}
