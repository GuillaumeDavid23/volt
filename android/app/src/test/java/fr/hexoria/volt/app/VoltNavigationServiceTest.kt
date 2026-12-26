package fr.hexoria.volt.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.location.Location
import android.location.LocationManager
import androidx.core.app.NotificationCompat
import app.organicmaps.R
import app.organicmaps.routing.NavigationService
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.OrganicMaps
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.sound.TtsPlayer
import app.organicmaps.sdk.util.Config as AppConfig
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.notification.VoltNavigationNotification
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers

/** Refused notifications must not switch the driving alerts off, and a lost position must not look current. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [
        VoltNavigationServiceTest.Core::class,
        VoltNavigationServiceTest.Settings::class,
        VoltNavigationServiceTest.Sdk::class,
    ],
)
class VoltNavigationServiceTest {
    private class Renderer : NavigationService.NotificationRenderer {
        var ticks = 0

        private fun build(context: Context) = NotificationCompat.Builder(context, NavigationService.CHANNEL_ID)
            .setContentTitle(if (VoltGuidanceSignal.positionLost) "lost" else "turn").build()

        override fun buildInitial(context: Context, carExtender: NotificationCompat.Extender?) = build(context)

        override fun buildUpdate(
            context: Context,
            info: RoutingInfo,
            carExtender: NotificationCompat.Extender?,
            force: Boolean,
        ) = build(context)

        override fun onNavigationUpdate(context: Context, info: RoutingInfo) {
            ticks++
        }

        override fun reset() = Unit
    }

    private val app = RuntimeEnvironment.getApplication()
    private val renderer = Renderer()
    private val statics = ArrayList<MockedStatic<*>>()
    private val routing = mock(RoutingController::class.java)
    private val controller = Robolectric.buildService(NavigationService::class.java)
    private val service = controller.get()

    /** In the order the app adds them: the signal at the start of the guidance, then the service. */
    private val listeners = listOf(VoltGuidanceSignal, service)
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Before
    fun navigate() {
        statics += mockStatic(Logger::class.java)
        Core.finished = false
        val routingStatic = mockStatic(RoutingController::class.java)
        routingStatic.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        statics += routingStatic
        `when`(routing.isNavigating).thenReturn(true)
        NavigationService.createNotificationChannel(app)
        NavigationService.setNotificationRenderer(renderer)
    }

    @After
    fun close() {
        NavigationService.setNotificationRenderer(null)
        VoltGuidanceSignal.onLocationUpdated(Location(LocationManager.GPS_PROVIDER))
        statics.forEach { it.close() }
    }

    private fun title() = manager.activeNotifications.singleOrNull()?.notification?.let(::titleOf)

    private fun titleOf(notification: Notification) =
        notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun alertsLiveWithoutTheNotificationPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        listeners.forEach { it.onLocationUpdated(Location(LocationManager.GPS_PROVIDER)) }
        assertEquals(1, renderer.ticks)
        assertNull(title())
    }

    @Test
    fun aLostPositionReplacesTheManoeuvreUntilTheNextPosition() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        listeners.forEach { it.onLocationUpdated(Location(LocationManager.GPS_PROVIDER)) }
        assertEquals(1, renderer.ticks)
        assertEquals("turn", title())
        listeners.forEach { it.onLocationUpdateTimeout() }
        assertEquals("lost", title())
        listeners.forEach { it.onLocationUpdated(Location(LocationManager.GPS_PROVIDER)) }
        assertEquals("turn", title())
        listeners.forEach { it.onLocationDisabled() }
        assertEquals("lost", title())
    }

    @Test
    fun aPositionLostOutsideGuidanceShowsNothing() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        `when`(routing.isNavigating).thenReturn(false)
        listeners.forEach { it.onLocationUpdateTimeout() }
        assertNull(title())
    }

    @Test
    fun theLostPositionNotificationHasNoFigure() {
        VoltNavigationNotification.install()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        listeners.forEach { it.onLocationUpdateTimeout() }
        val shown = manager.activeNotifications.single().notification
        assertEquals(app.getString(R.string.volt_nav_lost_title), titleOf(shown))
        val text = shown.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertFalse(text, text.any { it.isDigit() })
    }

    /** Whether the end of the service stops the voice. */
    private fun voiceStoppedAtTheEnd(finished: Boolean): Boolean {
        val sdk = mock(OrganicMaps::class.java)
        `when`(sdk.locationHelper).thenReturn(mock(LocationHelper::class.java))
        NavigationService.setOrganicMaps(sdk)
        var stopped = false
        val before = TtsPlayer.sDelegate
        TtsPlayer.sDelegate = object : TtsPlayer.Delegate {
            override fun playTurnNotifications(turnNotifications: Array<String>) = true

            override fun stop() {
                stopped = true
            }
        }
        try {
            controller.create()
            Core.finished = finished
            service.onLocationUpdated(Location(LocationManager.GPS_PROVIDER))
            controller.destroy()
        } finally {
            TtsPlayer.sDelegate = before
        }
        return stopped
    }

    @Test
    fun theArrivalIsSaidToItsEnd() = assertFalse(voiceStoppedAtTheEnd(finished = true))

    @Test
    fun aGuidanceStoppedOnTheWayIsSilentAtOnce() = assertTrue(voiceStoppedAtTheEnd(finished = false))

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter") // mirrors the native signatures
    @Implements(Framework::class)
    object Core {
        var finished = false

        @JvmStatic
        @Implementation
        fun nativeGenerateNotifications(announceStreets: Boolean): Array<String>? = null

        @JvmStatic
        @Implementation
        fun nativeIsRouteFinished() = finished

        @JvmStatic
        @Implementation
        fun nativeGetRouteFollowingInfo(): RoutingInfo = mock(RoutingInfo::class.java).also {
            val distance = Distance(300.0, "300", Distance.Units.Meters.ordinal.toByte())
            ReflectionHelpers.setField(it, "distToTurn", distance)
            ReflectionHelpers.setField(it, "distToTarget", distance)
            ReflectionHelpers.setField(it, "carDirection", CarDirection.TurnRight)
        }
    }

    @Suppress("UnusedParameter")
    @Implements(AppConfig::class)
    object Settings {
        var language = ""

        @JvmStatic
        @Implementation
        fun nativeGetBoolean(name: String, defaultValue: Boolean) = defaultValue

        @JvmStatic
        @Implementation
        fun nativeGetString(name: String, defaultValue: String) = if (name == "TtsLanguage") language else defaultValue
    }

    @Implements(OrganicMaps::class)
    object Sdk {
        @JvmStatic
        @Implementation
        @Suppress("ktlint:standard:function-naming", "FunctionNaming")
        fun __staticInitializer__() = Unit
    }
}
