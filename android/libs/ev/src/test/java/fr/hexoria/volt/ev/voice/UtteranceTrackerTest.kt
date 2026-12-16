package fr.hexoria.volt.ev.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UtteranceTrackerTest {
    private val t = UtteranceTracker()

    @Test
    fun utteranceEndsExactlyOnce() {
        assertTrue(t.begin("a"))
        assertTrue(t.onStart("a"))
        assertFalse(t.onStart("a"))
        assertTrue(t.onAudio("a"))
        assertFalse(t.onAudio("a"))
        assertTrue(t.onDone("a"))
        // Late engine callbacks and timers after the end are ignored.
        assertFalse(t.onError("a"))
        assertFalse(t.onDone("a"))
        assertFalse(t.onTotalTimeout("a"))
        assertTrue(t.isEmpty)
    }

    @Test
    fun startTimeoutOnlyFailsAnUtteranceThatHasNotStarted() {
        t.begin("a")
        t.begin("b")
        t.onStart("b")
        assertTrue(t.onStartTimeout("a"))
        assertFalse(t.onStartTimeout("b"))
        assertTrue(t.isPending("b"))
        // The engine starts "a" after the system voice took over: nothing is reported, no double instruction.
        assertFalse(t.onStart("a"))
        assertFalse(t.onDone("a"))
    }

    @Test
    fun errorAfterTimeoutIsIgnored() {
        t.begin("a")
        assertTrue(t.onTotalTimeout("a"))
        assertFalse(t.onError("a"))
    }

    @Test
    fun duplicateIdIsRefused() {
        assertTrue(t.begin("a"))
        assertFalse(t.begin("a"))
    }

    @Test
    fun cancelAndCloseSilenceEverything() {
        t.begin("a")
        t.begin("b")
        assertEquals(setOf("a", "b"), t.cancelAll())
        assertFalse(t.onDone("a"))
        assertFalse(t.onStart("b"))
        assertTrue(t.begin("c"))
        assertEquals(setOf("c"), t.close())
        assertFalse(t.begin("d"))
        assertFalse(t.onDone("c"))
    }

    @Test
    fun unknownIdsAreIgnored() {
        assertFalse(t.onStart("x"))
        assertFalse(t.onAudio("x"))
        assertFalse(t.onDone("x"))
        assertFalse(t.onStartTimeout("x"))
    }

    @Test
    fun voiceAvailabilityFromEngineFlags() {
        assertEquals(VoiceAvailability.OFFLINE, VoiceAvailability.of(false, null))
        assertEquals(VoiceAvailability.OFFLINE, VoiceAvailability.of(false, setOf("embeddedTts")))
        assertEquals(VoiceAvailability.NETWORK, VoiceAvailability.of(true, emptySet()))
        assertEquals(VoiceAvailability.NETWORK, VoiceAvailability.of(false, setOf("networkTts")))
        assertEquals(VoiceAvailability.OFFLINE, VoiceAvailability.of(false, setOf("networkTts", "embeddedTts")))
        assertEquals(VoiceAvailability.NOT_INSTALLED, VoiceAvailability.of(false, setOf("notInstalled")))
        assertEquals(VoiceAvailability.NOT_INSTALLED, VoiceAvailability.of(true, setOf("notInstalled")))
    }

    @Test
    fun actNowFallsBackFasterThanPreview() {
        val now = NavAnnouncementPlanner.startTimeoutMs(AnnouncementKind.MANEUVER_NOW)
        val preview = NavAnnouncementPlanner.startTimeoutMs(AnnouncementKind.MANEUVER_PREVIEW)
        assertTrue(now < preview)
        assertTrue(now <= 1_500)
        AnnouncementKind.entries.forEach {
            assertTrue(NavAnnouncementPlanner.startTimeoutMs(it) <= NavAnnouncementPlanner.MAX_START_MS)
        }
    }
}
