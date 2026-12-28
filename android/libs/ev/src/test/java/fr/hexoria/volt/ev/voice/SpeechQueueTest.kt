package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.voice.SpeechAction.CancelSynthesis
import fr.hexoria.volt.ev.voice.SpeechAction.Dropped
import fr.hexoria.volt.ev.voice.SpeechAction.Play
import fr.hexoria.volt.ev.voice.SpeechAction.Stop
import fr.hexoria.volt.ev.voice.SpeechAction.Synthesize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechQueueTest {
    private var now = 0L
    private val queue = SpeechQueue { now }

    private fun req(
        maneuver: Int,
        kind: AnnouncementKind = AnnouncementKind.MANEUVER_NOW,
        route: Int = 0,
        deadline: Long = 1_000,
        expires: Long = 5_000,
    ) = SpeechRequest(AnnouncementKey(route, maneuver, kind), "m$maneuver $kind", deadline, expires)

    @Test
    fun neuralPlaysWhenReadyInTime() {
        val r = req(1)
        assertEquals(listOf(Synthesize(r)), queue.submit(r, SpeechSource.NEURAL))
        now = 300
        assertEquals(listOf(Play(r, SpeechSource.NEURAL)), queue.onSynthesized(r.key, success = true))
        assertEquals(emptyList<SpeechAction>(), queue.onPlaybackDone(r.key))
        assertEquals(0, queue.pendingCount)
    }

    @Test
    fun lateSynthesisFallsBackOnceAndLateAudioIsIgnored() {
        val r = req(1)
        queue.submit(r, SpeechSource.NEURAL)
        now = 1_000
        assertEquals(listOf(CancelSynthesis(r), Play(r, SpeechSource.SYSTEM)), queue.tick())
        assertEquals(emptyList<SpeechAction>(), queue.onSynthesized(r.key, success = true))
        queue.onPlaybackDone(r.key)
        assertEquals(listOf(Dropped(r, DropReason.DUPLICATE)), queue.submit(r, SpeechSource.SYSTEM))
    }

    @Test
    fun failedSynthesisUsesSystemVoice() {
        val r = req(1)
        queue.submit(r, SpeechSource.NEURAL)
        assertEquals(listOf(Play(r, SpeechSource.SYSTEM)), queue.onSynthesized(r.key, success = false))
    }

    @Test
    fun failedNeuralPlaybackRetriesOnSystemThenGivesUp() {
        val r = req(1)
        queue.submit(r, SpeechSource.CACHE)
        assertEquals(listOf(Play(r, SpeechSource.SYSTEM)), queue.onPlaybackFailed(r.key))
        assertEquals(emptyList<SpeechAction>(), queue.onPlaybackFailed(r.key))
        assertNull(queue.playing)
        assertEquals(listOf(Dropped(r, DropReason.DUPLICATE)), queue.submit(r, SpeechSource.SYSTEM))
    }

    @Test
    fun anInstructionCutByAFailureNearItsExpiryIsStillSaid() {
        val r = req(1, expires = 5_000)
        queue.submit(r, SpeechSource.CACHE)
        now = 6_000
        assertEquals(listOf(Play(r, SpeechSource.SYSTEM)), queue.onPlaybackFailed(r.key))
    }

    @Test
    fun afterAFailureTheNewerInstructionIsSaidNotTheOldOne() {
        val old = req(1)
        val newer = req(2)
        queue.submit(old, SpeechSource.CACHE)
        queue.submit(newer, SpeechSource.SYSTEM)
        assertEquals(
            listOf(Dropped(old, DropReason.SUPERSEDED), Play(newer, SpeechSource.SYSTEM)),
            queue.onPlaybackFailed(old.key),
        )
    }

    @Test
    fun aNewerPreviewDoesNotReplaceAnUrgentInstructionThatFailed() {
        val urgent = req(1)
        queue.submit(urgent, SpeechSource.CACHE)
        queue.submit(req(2, AnnouncementKind.MANEUVER_PREVIEW), SpeechSource.SYSTEM)
        assertEquals(listOf(Play(urgent, SpeechSource.SYSTEM)), queue.onPlaybackFailed(urgent.key))
    }

    @Test
    fun oneAtATimeHighestPriorityFirst() {
        val playing = req(1, AnnouncementKind.EV_ARRIVAL_BATTERY)
        queue.submit(playing, SpeechSource.SYSTEM)
        val info = req(2, AnnouncementKind.RECALCULATING)
        val urgent = req(2, AnnouncementKind.MANEUVER_NOW)
        assertEquals(emptyList<SpeechAction>(), queue.submit(info, SpeechSource.SYSTEM))
        // The urgent instruction cuts the EV information, which is said again afterwards, before the info.
        assertEquals(
            listOf(Stop(playing), Play(urgent, SpeechSource.SYSTEM)),
            queue.submit(urgent, SpeechSource.SYSTEM),
        )
        assertEquals(listOf(Play(playing, SpeechSource.SYSTEM)), queue.onPlaybackDone(urgent.key))
        assertEquals(listOf(Play(info, SpeechSource.SYSTEM)), queue.onPlaybackDone(playing.key))
    }

    @Test
    fun duplicatesAreNeverSpoken() {
        val r = req(1)
        queue.submit(r, SpeechSource.SYSTEM)
        val again = r.copy(text = "other")
        assertEquals(listOf(Dropped(again, DropReason.DUPLICATE)), queue.submit(again, SpeechSource.NEURAL))
    }

    @Test
    fun newerPreviewNeverReplacesAnOlderActNowInstruction() {
        val playing = req(1, AnnouncementKind.MANEUVER_PREVIEW)
        queue.submit(playing, SpeechSource.SYSTEM)
        val now2 = req(2, AnnouncementKind.MANEUVER_NOW)
        queue.submit(now2, SpeechSource.SYSTEM) // cuts the preview
        val preview3 = req(3, AnnouncementKind.MANEUVER_PREVIEW)
        assertEquals(emptyList<SpeechAction>(), queue.submit(preview3, SpeechSource.SYSTEM))
        // The act-now instruction is finished first, then the preview.
        assertEquals(now2, queue.playing)
        assertEquals(listOf(Play(preview3, SpeechSource.SYSTEM)), queue.onPlaybackDone(now2.key))
    }

    @Test
    fun newManeuverSupersedesQueuedOlderOnes() {
        val playing = req(1)
        queue.submit(playing, SpeechSource.SYSTEM)
        val old = req(2, AnnouncementKind.MANEUVER_PREVIEW)
        queue.submit(old, SpeechSource.NEURAL)
        val newer = req(3, AnnouncementKind.MANEUVER_PREVIEW)
        val out = queue.submit(newer, SpeechSource.SYSTEM)
        assertEquals(listOf(CancelSynthesis(old), Dropped(old, DropReason.SUPERSEDED)), out)
        assertEquals(playing, queue.playing)
    }

    @Test
    fun expiredRequestsAreDroppedUnspoken() {
        val playing = req(1)
        queue.submit(playing, SpeechSource.SYSTEM)
        val r = req(1, AnnouncementKind.EV_CHARGE_STOP, expires = 2_000)
        queue.submit(r, SpeechSource.SYSTEM)
        now = 2_001
        assertEquals(listOf(Dropped(r, DropReason.EXPIRED)), queue.onPlaybackDone(playing.key))
    }

    @Test
    fun passingAManeuverStopsAndDropsWhatIsAboutIt() {
        val playing = req(1)
        queue.submit(playing, SpeechSource.SYSTEM)
        val next = req(2)
        queue.submit(next, SpeechSource.SYSTEM)
        assertEquals(listOf(Stop(playing), Play(next, SpeechSource.SYSTEM)), queue.onManeuverPassed(0, 1))
    }

    @Test
    fun routeChangeStopsEverythingAndRejectsOldRequests() {
        val playing = req(1)
        queue.submit(playing, SpeechSource.SYSTEM)
        val synth = req(2, AnnouncementKind.EV_CHARGE_STOP)
        queue.submit(synth, SpeechSource.NEURAL)
        val out = queue.onRouteChanged(1)
        assertEquals(listOf(Stop(playing), CancelSynthesis(synth), Dropped(synth, DropReason.STALE_ROUTE)), out)
        assertEquals(0, queue.pendingCount)
        assertEquals(listOf(Dropped(synth, DropReason.STALE_ROUTE)), queue.submit(synth, SpeechSource.SYSTEM))
        assertEquals(emptyList<SpeechAction>(), queue.onSynthesized(synth.key, success = true))
        val fresh = req(1, route = 1)
        assertEquals(listOf(Play(fresh, SpeechSource.SYSTEM)), queue.submit(fresh, SpeechSource.SYSTEM))
    }

    @Test
    fun callHoldsUrgentInstructionAndReplaysItOnce() {
        val r = req(1)
        queue.submit(r, SpeechSource.SYSTEM)
        assertEquals(listOf(Stop(r)), queue.hold())
        val waiting = req(1, AnnouncementKind.ARRIVAL)
        assertEquals(emptyList<SpeechAction>(), queue.submit(waiting, SpeechSource.SYSTEM))
        assertEquals(listOf(Play(r, SpeechSource.SYSTEM)), queue.resume())
        assertEquals(listOf(Stop(r), Dropped(r, DropReason.INTERRUPTED)), queue.hold())
    }

    @Test
    fun interruptedInformationIsNotReplayed() {
        val r = req(1, AnnouncementKind.EV_ARRIVAL_BATTERY)
        queue.submit(r, SpeechSource.SYSTEM)
        assertEquals(listOf(Stop(r), Dropped(r, DropReason.INTERRUPTED)), queue.hold())
    }

    @Test
    fun longCallDropsWhatExpiredMeanwhile() {
        queue.hold()
        val r = req(1, expires = 3_000)
        queue.submit(r, SpeechSource.NEURAL)
        now = 1_000
        assertEquals(listOf(CancelSynthesis(r)), queue.tick())
        now = 10_000
        assertEquals(listOf(Dropped(r, DropReason.EXPIRED)), queue.resume())
    }

    @Test
    fun mutedLevelMarksTheKeyDone() {
        val r = req(1, AnnouncementKind.RECALCULATING)
        assertEquals(listOf(Dropped(r, DropReason.MUTED)), queue.submit(r, SpeechSource.NONE))
        assertEquals(listOf(Dropped(r, DropReason.DUPLICATE)), queue.submit(r, SpeechSource.SYSTEM))
        assertTrue(queue.playing == null)
    }

    @Test
    fun actNowCutsAPreviewBeingSaidAndThePreviewIsNotRepeated() {
        val preview = req(1, AnnouncementKind.MANEUVER_PREVIEW)
        queue.submit(preview, SpeechSource.SYSTEM)
        val now1 = req(1, AnnouncementKind.MANEUVER_NOW)
        assertEquals(
            listOf(Stop(preview), Dropped(preview, DropReason.PREEMPTED), Play(now1, SpeechSource.SYSTEM)),
            queue.submit(now1, SpeechSource.SYSTEM),
        )
        assertEquals(emptyList<SpeechAction>(), queue.onPlaybackDone(preview.key)) // late end of the cut one
        assertEquals(emptyList<SpeechAction>(), queue.onPlaybackDone(now1.key))
        assertEquals(0, queue.pendingCount)
    }

    @Test
    fun actNowCutsAnEvAnnouncementWhichIsSaidOnceAfterwards() {
        val ev = req(1, AnnouncementKind.EV_CHARGE_STOP)
        queue.submit(ev, SpeechSource.SYSTEM)
        val urgent = req(2, AnnouncementKind.MANEUVER_NOW)
        assertEquals(listOf(Stop(ev), Play(urgent, SpeechSource.SYSTEM)), queue.submit(urgent, SpeechSource.SYSTEM))
        assertEquals(listOf(Play(ev, SpeechSource.SYSTEM)), queue.onPlaybackDone(urgent.key))
        val urgent2 = req(3, AnnouncementKind.MANEUVER_NOW)
        assertEquals(
            listOf(Stop(ev), Dropped(ev, DropReason.PREEMPTED), Play(urgent2, SpeechSource.SYSTEM)),
            queue.submit(urgent2, SpeechSource.SYSTEM),
        )
    }

    @Test
    fun anUrgentInstructionIsNeverCut() {
        val first = req(1, AnnouncementKind.MANEUVER_NOW)
        queue.submit(first, SpeechSource.SYSTEM)
        val second = req(2, AnnouncementKind.EV_LOW_BATTERY)
        assertEquals(emptyList<SpeechAction>(), queue.submit(second, SpeechSource.SYSTEM))
        assertEquals(first, queue.playing)
        assertEquals(listOf(Play(second, SpeechSource.SYSTEM)), queue.onPlaybackDone(first.key))
    }
}
