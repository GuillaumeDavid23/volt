package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.voice.AnnouncementVerdict.QUEUED
import fr.hexoria.volt.ev.voice.AnnouncementVerdict.TOO_CLOSE_TO_MANEUVER
import fr.hexoria.volt.ev.voice.AnnouncementVerdict.VOICE_BUSY
import org.junit.Assert.assertEquals
import org.junit.Test

class AnnouncementPolicyTest {
    private fun v(kind: AnnouncementKind, d: Double?, speed: Double?, busy: Boolean = false) =
        SecondaryAnnouncementPolicy.verdict(kind, ManeuverProximity(d, speed), busy)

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
        assertEquals(QUEUED, SecondaryAnnouncementPolicy.verdict(AnnouncementKind.EV_ARRIVAL_BATTERY, null, false))
    }
}
