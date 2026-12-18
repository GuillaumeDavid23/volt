package fr.hexoria.volt.ev.telemetry

import java.io.File

/**
 * Sends closed segments of a [PersistentQueue], oldest first, one HTTP request per segment, and deletes a segment
 * only once the server acknowledged it. Idempotent: every record carries a unique `id`, and the server ignores ids it
 * already stored, so a segment re-sent after a lost answer creates no duplicate.
 *
 * Pure logic: the app provides [send] (HTTP) and calls [runOnce] from its background thread when the network is up.
 */
class TelemetryUploader(
    private val queue: PersistentQueue,
    private val send: (body: String) -> SendResult,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Checked before every request: false once the driver turned telemetry off, so no new request leaves. */
    private val allowed: () -> Boolean = { true },
) {
    enum class SendResult {
        /** Stored (or already stored). */
        OK,

        /** Network error, timeout, 5xx, 429: keep the segment and retry later. */
        RETRY,

        /** 401/403: the device token is wrong or revoked. Stop until the user fixes it. */
        AUTH_FAILED,

        /** 400/413/422: the server will never accept this segment. Drop it so it cannot block the queue. */
        REJECTED,
    }

    enum class Outcome { IDLE, SENT, BACKING_OFF, AUTH_FAILED }

    private var failures = 0
    private var nextTryMs = 0L

    /** Segments dropped because the server refused them. */
    var rejectedSegments = 0
        private set

    /** Lifts the back-off once (manual "send now"); failures still count for the next automatic attempt. */
    fun retryNow() {
        nextTryMs = 0L
    }

    /** Delay before the next attempt after a failure, doubling from [MIN_BACKOFF_MS] up to [MAX_BACKOFF_MS]. */
    fun backoffMs(): Long = if (failures ==
        0
    ) {
        0
    } else {
        minOf(MAX_BACKOFF_MS, MIN_BACKOFF_MS shl minOf(failures - 1, SHIFT_CAP))
    }

    /**
     * Sends up to [maxSegments] segments. [rollCurrent] also closes the segment being written (periodic flush or end
     * of session) so recent records leave without waiting for the segment to fill.
     */
    fun runOnce(maxSegments: Int = DEFAULT_MAX_SEGMENTS, rollCurrent: Boolean = false): Outcome {
        val now = clock()
        if (now < nextTryMs) return Outcome.BACKING_OFF
        if (rollCurrent) queue.roll()
        var sent = 0
        for (segment in queue.closedSegments().take(maxSegments)) {
            if (!allowed()) return Outcome.IDLE
            val lines = PersistentQueue.readSegment(segment)
            if (lines.isEmpty()) {
                queue.delete(segment)
                continue
            }
            when (send(batchBody(segment, lines))) {
                SendResult.OK -> {
                    queue.delete(segment)
                    failures = 0
                    sent++
                }

                SendResult.REJECTED -> {
                    queue.delete(segment)
                    rejectedSegments++
                }

                SendResult.RETRY -> {
                    failures++
                    nextTryMs = clock() + backoffMs()
                    return Outcome.BACKING_OFF
                }

                SendResult.AUTH_FAILED -> {
                    failures++
                    nextTryMs = clock() + MAX_BACKOFF_MS
                    return Outcome.AUTH_FAILED
                }
            }
        }
        return if (sent > 0) Outcome.SENT else Outcome.IDLE
    }

    companion object {
        const val SCHEMA = 1
        const val DEFAULT_MAX_SEGMENTS = 8
        const val MIN_BACKOFF_MS = 30_000L
        const val MAX_BACKOFF_MS = 30 * 60_000L
        private const val SHIFT_CAP = 10

        /** Request body: records are already JSON, so they are joined, not re-encoded. */
        fun batchBody(segment: File, lines: List<String>): String = buildString {
            append("{\"schema\":").append(SCHEMA)
            append(",\"batch\":\"").append(segment.name).append("\",\"events\":[")
            lines.joinTo(this, ",")
            append("]}")
        }
    }
}
