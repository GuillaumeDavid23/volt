package fr.hexoria.volt.ev.maps

import kotlin.math.abs

/**
 * Time left for a download, only when it can be told honestly: at least [MIN_WINDOW_MS] of progress, and a rate
 * that did not swing by more than [MAX_SWING] between the two halves of the window. Otherwise null, and the screen
 * shows bytes and regions only, never an invented figure.
 */
class DownloadEta {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    fun add(timeMs: Long, downloadedBytes: Long) {
        if (samples.isNotEmpty() && downloadedBytes < samples.last().second) samples.clear()
        samples.addLast(timeMs to downloadedBytes)
        while (samples.size > 2 && timeMs - samples.first().first > WINDOW_MS) samples.removeFirst()
    }

    fun reset() = samples.clear()

    /** Seconds left, or null when not reliable. */
    fun secondsLeft(totalBytes: Long): Long? {
        if (samples.size < 3) return null
        val (t0, b0) = samples.first()
        val (t1, b1) = samples.last()
        if (t1 - t0 < MIN_WINDOW_MS || b1 <= b0 || totalBytes <= b1) return null
        val mid = samples.minBy { abs(it.first - (t0 + t1) / 2) }
        val first = rate(samples.first(), mid) ?: return null
        val second = rate(mid, samples.last()) ?: return null
        if (abs(first - second) / maxOf(first, second) > MAX_SWING) return null
        val rate = (b1 - b0).toDouble() / (t1 - t0)
        return ((totalBytes - b1) / rate / MS_PER_S).toLong()
    }

    private fun rate(a: Pair<Long, Long>, b: Pair<Long, Long>): Double? {
        val dt = b.first - a.first
        if (dt <= 0) return null
        return (b.second - a.second).toDouble() / dt
    }

    private companion object {
        const val WINDOW_MS = 30_000L
        const val MIN_WINDOW_MS = 10_000L
        const val MAX_SWING = 0.5
        const val MS_PER_S = 1000.0
    }
}
