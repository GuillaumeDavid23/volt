package fr.hexoria.volt.ev.telemetry

/**
 * Frame durations aggregated between two [TelemetryTypes.PERF] records: a fixed histogram (1 ms buckets up to
 * [MAX_MS]) so adding a frame costs no allocation, whatever the frame rate.
 */
class FrameStats {
    private val buckets = IntArray(MAX_MS + 1)
    private var frames = 0
    private var janky = 0
    private var maxMs = 0.0

    @Synchronized
    fun add(durationNs: Long) {
        val ms = durationNs / NS_PER_MS
        buckets[ms.toInt().coerceIn(0, MAX_MS)]++
        frames++
        if (ms > JANK_MS) janky++
        if (ms > maxMs) maxMs = ms
    }

    /** Fields of a perf record, then resets; null when no frame was drawn. */
    @Synchronized
    fun drain(): Map<String, Any?>? {
        if (frames == 0) return null
        val out = mapOf(
            "frames" to frames,
            "janky" to janky,
            "p50_ms" to percentile(PERCENTILE_50),
            "p95_ms" to percentile(PERCENTILE_95),
            "max_ms" to maxMs,
        )
        buckets.fill(0)
        frames = 0
        janky = 0
        maxMs = 0.0
        return out
    }

    private fun percentile(p: Double): Int {
        val target = kotlin.math.ceil(frames * p).toInt()
        var seen = 0
        for (i in buckets.indices) {
            seen += buckets[i]
            if (seen >= target) return i
        }
        return MAX_MS
    }

    companion object {
        const val MAX_MS = 250
        const val JANK_MS = 1000.0 / 60

        private const val NS_PER_MS = 1_000_000.0
        private const val PERCENTILE_50 = 0.5
        private const val PERCENTILE_95 = 0.95
    }
}
