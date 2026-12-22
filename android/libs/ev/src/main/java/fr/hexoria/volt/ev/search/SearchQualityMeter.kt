package fr.hexoria.volt.ev.search

/**
 * Measures how a search went, without what was searched: only the number of characters is ever read. One record per
 * search, not per typed letter: when a result is chosen, when the text is cleared or when the screen closes.
 */
class SearchQualityMeter(private val clock: () -> Long, private val emit: (Map<String, Any?>) -> Unit) {
    private var startMs = 0L
    private var firstMs: Long? = null
    private var totalMs: Long? = null
    private var results = 0
    private var length = 0

    fun started(textLength: Int) {
        startMs = clock()
        firstMs = null
        totalMs = null
        results = 0
        length = textLength
    }

    fun results(count: Int) {
        if (startMs == 0L) return
        if (firstMs == null && count > 0) firstMs = clock() - startMs
        results = count
    }

    fun ended() {
        if (startMs != 0L && totalMs == null) totalMs = clock() - startMs
    }

    /** [rank] from 1 in the list shown. */
    fun chosen(rank: Int) = close(rank)

    fun left() = close(null)

    private fun close(rank: Int?) {
        if (startMs == 0L) return
        startMs = 0L
        // One or two letters typed then deleted say nothing about the search.
        if (rank == null && length < MIN_LENGTH) return
        emit(
            mapOf(
                "first_ms" to firstMs,
                "total_ms" to totalMs,
                "results" to results,
                "chosen_rank" to rank,
                "length" to length,
            ),
        )
    }

    private companion object {
        const val MIN_LENGTH = 3
    }
}
