package fr.hexoria.volt.app

import android.os.Looper
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.voice.VoltDriverAnnouncer
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.ev.announce.AnnouncementResult
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.voice.GuidanceGate
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alerts and instructions are decided on the same position: the alert must wait for the instruction. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [VoltNavigationServiceTest.Settings::class, VoltNavigationServiceTest.Sdk::class],
)
class VoltNavVoiceTest {
    @Test
    fun anAlertWaitsForAnInstructionJustHandedToTheSystemVoice() {
        mockStatic(Logger::class.java).use {
            mockStatic(RoutingController::class.java).use { controller ->
                controller.`when`<RoutingController> { RoutingController.get() }
                    .thenReturn(mock(RoutingController::class.java))
                val alert = DriverAnnouncement("zone", "Zone de danger", AnnouncementUrgency.SECONDARY, 20_000)
                assertFalse(VoltNavVoice.playTurnNotifications(arrayOf("Tournez à droite")))
                assertEquals(AnnouncementResult.RETRY_LATER, VoltDriverAnnouncer.submit(alert, null))
                VoltNavVoice.onSystemVoiceStarted("Tournez à droite")
                VoltNavVoice.onSystemVoiceEnded("Tournez à droite")
                shadowOf(Looper.getMainLooper()).idle()
                // A second sentence may follow at once.
                assertEquals(AnnouncementResult.RETRY_LATER, VoltDriverAnnouncer.submit(alert, null))
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(GuidanceGate.GAP_MS))
                assertEquals(AnnouncementResult.QUEUED, VoltDriverAnnouncer.submit(alert, null))
            }
        }
    }
}
