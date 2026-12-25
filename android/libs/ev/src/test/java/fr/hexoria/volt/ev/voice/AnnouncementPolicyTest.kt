package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.voice.AnnouncementVerdict.QUEUED
import fr.hexoria.volt.ev.voice.AnnouncementVerdict.TOO_CLOSE_TO_MANEUVER
import fr.hexoria.volt.ev.voice.AnnouncementVerdict.VOICE_BUSY
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnouncementPolicyTest {
    private fun v(kind: AnnouncementKind, d: Double?, speed: Double?, busy: Boolean = false) =
        SecondaryAnnouncementPolicy.verdict(kind, ManeuverProximity(d, speed), AudioContext(busy))

    @Test
    fun atMotorwaySpeedTheMarginIsATime() {
        // 130 km/h: 1 km is 28 s, enough; 600 m is 17 s, too close although beyond the old 500 m guard.
        assertEquals(QUEUED, v(AnnouncementKind.EV_CHARGE_STOP, 1_000.0, 36.1))
        assertEquals(TOO_CLOSE_TO_MANEUVER, v(AnnouncementKind.EV_CHARGE_STOP, 600.0, 36.1))
    }

    @Test
    fun inTownASlowCarMayHearItCloser() {
        // 30 km/h: 200 m is 24 s.
        assertEquals(QUEUED, v(AnnouncementKind.EV_ARRIVAL_BATTERY, 200.0, 8.3))
        assertEquals(TOO_CLOSE_TO_MANEUVER, v(AnnouncementKind.EV_ARRIVAL_BATTERY, 120.0, 2.5))
    }

    @Test
    fun unknownOrNullSpeedFallsBackToADistance() {
        assertEquals(TOO_CLOSE_TO_MANEUVER, v(AnnouncementKind.EV_CHARGE_STOP, 400.0, null))
        assertEquals(QUEUED, v(AnnouncementKind.EV_CHARGE_STOP, 600.0, 0.5))
    }

    @Test
    fun secondaryNeverStartsOverTheVoiceButUrgentIsAlwaysQueued() {
        assertEquals(VOICE_BUSY, v(AnnouncementKind.EV_CHARGE_STOP, 5_000.0, 20.0, busy = true))
        assertEquals(QUEUED, v(AnnouncementKind.EV_LOW_BATTERY, 50.0, 30.0, busy = true))
    }

    @Test
    fun withoutRouteASecondaryMessageIsQueued() {
        assertEquals(
            QUEUED,
            SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_ARRIVAL_BATTERY, null, AudioContext(false)),
        )
    }

    @Test
    fun noSecondaryMessageRightAfterAnother() {
        val justSpoke = AudioContext(voiceBusy = false, msSinceLastSpeech = 3_000)
        assertEquals(VOICE_BUSY, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_CHARGE_STOP, null, justSpoke))
        val later = AudioContext(voiceBusy = false, msSinceLastSpeech = 9_000)
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_CHARGE_STOP, null, later))
        // An urgent one never waits for the gap.
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_LOW_BATTERY, null, justSpoke))
    }

    @Test
    fun informationAloneDoesNotLowerTheMusic() {
        val music = AudioContext(voiceBusy = false, musicActive = true)
        assertEquals(
            AnnouncementVerdict.MUSIC_PLAYING,
            SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_ARRIVAL_BATTERY, null, music),
        )
        // A charging stop is useful advice: said, the music is only lowered for it.
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_CHARGE_STOP, null, music))
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_LOW_BATTERY, null, music))
        // So are a danger zone, speeding, or a charge to plan.
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.DRIVING_ALERT, null, music))
    }

    @Test
    fun theSameSubjectIsNotRepeatedWithinTheCooldown() {
        val guard = RepeatGuard(cooldownMs = 60_000)
        assertEquals(false, guard.isRepeat("stop-1", 0))
        guard.record("stop-1", 0)
        assertEquals(true, guard.isRepeat("stop-1", 30_000))
        assertEquals(false, guard.isRepeat("stop-2", 30_000))
        assertEquals(false, guard.isRepeat("stop-1", 60_000))
    }
}
