package fr.hexoria.volt.ev.voice

/**
 * Watches one utterance synthesized while it is played, from the playback position: tells a voice that got stuck
 * in the middle of a sentence, and measures the holes the listener hears when the synthesis is slower than the
 * speech. Frames are counted on the same scale; single-threaded. Call [onPoll] every few tens of milliseconds.
 */
class PlaybackWatch(private val endMarginFrames: Long) {
    enum class Verdict { PLAYING, STUCK, FINISHED }

    private var lastHead = 0L
    private var lastMoveAt = 0L
    private var lastPollAt = 0L

    /** Silence heard inside the sentence because the next frames were not ready. */
    var gapMs = 0L
        private set

    val tooSlow: Boolean get() = gapMs >= MAX_GAP_MS

    /** [head]: frames played, [written]: frames given to the speaker, [complete]: nothing more will be written. */
    fun onPoll(nowMs: Long, head: Long, written: Long, complete: Boolean): Verdict {
        if (complete && head >= written) return Verdict.FINISHED
        if (head <= 0) return Verdict.PLAYING // not started: the start timeout decides
        if (head != lastHead) {
            lastHead = head
            lastMoveAt = nowMs
        } else if (!complete && head >= written) {
            // A main thread that was busy sees one long step: only a part of it is known to be silence.
            gapMs += minOf(nowMs - lastPollAt, MAX_STEP_MS)
        }
        lastPollAt = nowMs
        if (nowMs - lastMoveAt < STUCK_MS) return Verdict.PLAYING
        // Some outputs never report the very last frames: the sentence was said.
        return if (complete && written - head <= endMarginFrames) Verdict.FINISHED else Verdict.STUCK
    }

    companion object {
        /** Longer than any hole of a usable voice, short enough to say the instruction again in time. */
        const val STUCK_MS = 700L
        const val MAX_GAP_MS = 300L
        private const val MAX_STEP_MS = 100L
    }
}

/**
 * Decides when the built-in voice is set aside for the rest of the trip, the system voice then saying everything:
 * at once if it got stuck in a sentence or was heard in pieces, at the second failure otherwise.
 */
class TripVoiceGuard {
    private var failures = 0

    fun onFailure(outcome: SynthesisOutcome): Boolean {
        failures++
        return outcome == SynthesisOutcome.STUCK || failures >= MAX_FAILURES
    }

    fun reset() {
        failures = 0
    }

    companion object {
        const val MAX_FAILURES = 2

        /** Synthesis time over speech time: above it, a phone busy with the map would speak in pieces. */
        const val MAX_REAL_TIME_FACTOR = 0.7
    }
}
