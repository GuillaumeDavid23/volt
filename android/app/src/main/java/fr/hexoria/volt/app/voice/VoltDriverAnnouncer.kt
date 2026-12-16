package fr.hexoria.volt.app.voice

import fr.hexoria.volt.ev.announce.AnnouncementResult
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncer
import fr.hexoria.volt.ev.voice.Announcement
import fr.hexoria.volt.ev.voice.AnnouncementKind
import fr.hexoria.volt.ev.voice.AnnouncementVerdict

/** Driving alerts (PR #10) spoken through the VoltNav speech queue (PR #6). Main thread. */
object VoltDriverAnnouncer : DriverAnnouncer {
    override fun submit(announcement: DriverAnnouncement, speedMps: Double?): AnnouncementResult {
        val kind = when (announcement.urgency) {
            AnnouncementUrgency.URGENT -> AnnouncementKind.EV_LOW_BATTERY
            AnnouncementUrgency.SECONDARY -> AnnouncementKind.EV_ARRIVAL_BATTERY
        }
        val verdict = VoltNavVoice.announce(
            Announcement(kind, announcement.text, announcement.id, announcement.validForMs),
            speedMps,
        )
        return when (verdict) {
            AnnouncementVerdict.QUEUED -> AnnouncementResult.QUEUED

            AnnouncementVerdict.TOO_CLOSE_TO_MANEUVER, AnnouncementVerdict.VOICE_BUSY -> AnnouncementResult.RETRY_LATER

            // DUPLICATE: still queued, do not resubmit. MUTED: voice off.
            else -> AnnouncementResult.DROPPED
        }
    }
}
