package fr.hexoria.volt.ev.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidanceGateTest {
    private val gate = GuidanceGate()

    @Test
    fun anInstructionHoldsAnnouncementsBeforeItsSoundStarts() {
        assertFalse(gate.voiceBusy)
        gate.onGuidance(1_000)
        assertTrue(gate.voiceBusy)
        assertFalse(gate.release(1_500))
        gate.onStarted("turn", ours = false)
        assertEquals(GuidanceGate.GAP_MS, gate.onEnded("turn", 3_000))
        assertTrue(gate.release(3_300))
        assertFalse(gate.voiceBusy)
    }

    @Test
    fun theSecondSentenceOfAnInstructionIsNotCut() {
        gate.onGuidance(0)
        gate.onStarted("turn", ours = false)
        gate.onEnded("turn", 2_000)
        assertTrue(gate.voiceBusy)
        gate.onStarted("then", ours = false)
        assertFalse(gate.release(2_300))
        assertEquals(GuidanceGate.GAP_MS, gate.onEnded("then", 4_000))
        assertTrue(gate.release(4_300))
    }

    /** Ours ends because the instruction replaces it: the instruction itself has not started yet. */
    @Test
    fun theEndOfOurOwnAnnouncementDoesNotReleaseTheInstruction() {
        gate.onStarted("ours", ours = true)
        assertFalse(gate.held)
        gate.onGuidance(1_000)
        assertEquals(GuidanceGate.START_MS - 100, gate.onEnded("ours", 1_100))
        assertFalse(gate.release(1_400))
        assertTrue(gate.held)
    }

    @Test
    fun anInstructionNeverSaidHoldsNothingForLong() {
        assertEquals(GuidanceGate.START_MS, gate.onGuidance(1_000))
        assertTrue(gate.release(1_000 + GuidanceGate.START_MS))
        assertFalse(gate.held)
        assertFalse(gate.release(9_000))
    }

    @Test
    fun ourOwnAnnouncementHoldsNothing() {
        gate.onStarted("ours", ours = true)
        assertTrue(gate.voiceBusy)
        assertNull(gate.onEnded("ours", 1_000))
        assertFalse(gate.voiceBusy)
    }
}
