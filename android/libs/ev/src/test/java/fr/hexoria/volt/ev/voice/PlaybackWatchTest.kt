package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.voice.PlaybackWatch.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackWatchTest {
    private val watch = PlaybackWatch(endMarginFrames = 4_800)

    /** Polls every 20 ms from [from] to [to], the speaker playing 24 frames per ms up to what is written. */
    private fun play(from: Long, to: Long, complete: Boolean, written: (Long) -> Long): Verdict {
        for (t in from..to step 20) {
            val verdict = watch.onPoll(t, minOf(t * 24, written(t)), written(t), complete)
            if (verdict != Verdict.PLAYING) return verdict
        }
        return Verdict.PLAYING
    }

    @Test
    fun aFluentSentenceEnds() {
        assertEquals(Verdict.PLAYING, play(20, 2_000, complete = false) { it * 24 + 12_000 })
        assertEquals(Verdict.FINISHED, play(2_020, 4_000, complete = true) { 60_000 })
        assertFalse(watch.tooSlow)
    }

    @Test
    fun aVoiceThatStopsInTheMiddleIsStuck() {
        assertEquals(Verdict.STUCK, play(20, 4_000, complete = false) { 24_000 })
    }

    @Test
    fun aBlockedSpeakerIsStuckEvenWithEverythingWritten() {
        assertEquals(Verdict.PLAYING, watch.onPoll(20, 100, 60_000, true))
        assertEquals(Verdict.PLAYING, watch.onPoll(400, 100, 60_000, true))
        assertEquals(Verdict.STUCK, watch.onPoll(720, 100, 60_000, true))
    }

    @Test
    fun theVeryLastFramesNeverReportedAreAnEnd() {
        watch.onPoll(20, 58_000, 60_000, true)
        assertEquals(Verdict.FINISHED, watch.onPoll(720, 58_000, 60_000, true))
    }

    @Test
    fun aVoiceNotStartedIsLeftToTheStartTimeout() {
        assertEquals(Verdict.PLAYING, play(0, 0, complete = false) { 0 })
        assertEquals(Verdict.PLAYING, watch.onPoll(5_000, 0, 0, false))
        assertFalse(watch.tooSlow)
    }

    @Test
    fun aSlowSynthesisIsHeardAsHoles() {
        // 80 ms of speech every 160 ms.
        assertEquals(Verdict.PLAYING, play(20, 1_600, complete = false) { it / 160 * 1_920 + 1_920 })
        assertTrue(watch.tooSlow)
    }

    @Test
    fun aBusyMainThreadIsNotASlowVoice() {
        watch.onPoll(20, 480, 48_000, false)
        assertEquals(Verdict.PLAYING, watch.onPoll(1_520, 36_480, 48_000, false))
        assertFalse(watch.tooSlow)
    }

    @Test
    fun theBuiltInVoiceIsSetAsideWhenStuckOrAtTheSecondFailure() {
        val guard = TripVoiceGuard()
        assertFalse(guard.onFailure(SynthesisOutcome.TIMEOUT))
        assertTrue(guard.onFailure(SynthesisOutcome.ERROR))
        guard.reset()
        assertTrue(guard.onFailure(SynthesisOutcome.STUCK))
    }
}
