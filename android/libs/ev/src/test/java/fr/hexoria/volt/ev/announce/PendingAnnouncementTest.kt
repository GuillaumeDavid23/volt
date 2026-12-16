package fr.hexoria.volt.ev.announce

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingAnnouncementTest {
    private val alert =
        DriverAnnouncement("alert:CHARGE_NEEDED", "Recharge nécessaire", AnnouncementUrgency.URGENT, 30_000)

    @Test
    fun retriesUntilAcceptedWithTheValidityLeft() {
        val pending = PendingAnnouncement()
        pending.set(alert, nowMs = 0)
        val seen = mutableListOf<Long>()
        pending.flush(10_000, 30.0) { a, _ ->
            seen += a.validForMs
            AnnouncementResult.RETRY_LATER
        }
        assertEquals(alert.id, pending.id)
        pending.flush(20_000, 30.0) { a, _ ->
            seen += a.validForMs
            AnnouncementResult.QUEUED
        }
        assertEquals(listOf(20_000L, 10_000L), seen)
        assertNull(pending.id)
    }

    @Test
    fun outdatedAnnouncementsAreNeverSubmitted() {
        val pending = PendingAnnouncement()
        pending.set(alert, nowMs = 0)
        pending.flush(30_000, null) { _, _ -> error("must not be submitted") }
        assertNull(pending.id)
    }

    @Test
    fun aDroppedAnnouncementIsNotRetried() {
        val pending = PendingAnnouncement()
        pending.set(alert, nowMs = 0)
        pending.flush(1_000, null) { _, _ -> AnnouncementResult.DROPPED }
        assertNull(pending.id)
    }

    @Test
    fun withoutAnAnnouncerNothingIsSpoken() {
        DriverAnnouncements.register(null)
        assertEquals(AnnouncementResult.DROPPED, DriverAnnouncements.submit(alert, 20.0))
    }
}
