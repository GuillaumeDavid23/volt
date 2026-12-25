package fr.hexoria.volt.app

import android.location.Location
import android.location.LocationManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.radar.SpeedAssistCenter
import fr.hexoria.volt.ev.radar.SpeedAssistBoard
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSystemClock

/** The country is looked up from the first position: without it no danger zone was ever shown. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [
        VoltSpeedAssistTest.Core::class,
        VoltSpeedAssistTest.Maps::class,
        VoltNavigationServiceTest.Settings::class,
        VoltNavigationServiceTest.Sdk::class,
    ],
)
class VoltSpeedAssistTest {
    private val app = RuntimeEnvironment.getApplication()
    private val statics = ArrayList<MockedStatic<*>>()

    @Before
    fun navigate() {
        statics += mockStatic(Logger::class.java)
        val controller = mockStatic(RoutingController::class.java)
        controller.`when`<RoutingController> { RoutingController.get() }.thenReturn(mock(RoutingController::class.java))
        statics += controller
        `when`(MwmApplication.from(app).locationHelper.savedLocation)
            .thenReturn(Location(LocationManager.GPS_PROVIDER))
        SpeedAssistCenter.reset()
    }

    @After
    fun close() {
        SpeedAssistCenter.reset()
        statics.forEach { it.close() }
    }

    private fun banner(): String? {
        SpeedAssistCenter.onNavigationUpdate(app, mock(RoutingInfo::class.java))
        return SpeedAssistCenter.banner(app)
    }

    @Test
    fun aDangerZoneIsShownInFranceOnly() {
        Maps.country = "France_Centre"
        assertNotNull(banner())
        SpeedAssistCenter.reset()
        Maps.country = "Germany_Berlin"
        assertNull(banner())
    }

    @Test
    fun aZoneIsNoLongerShownWithoutARecentPosition() {
        Maps.country = "France_Centre"
        assertNotNull(banner())
        ShadowSystemClock.advanceBy(Duration.ofMillis(SpeedAssistBoard.MAX_AGE_MS + 1))
        assertNull(SpeedAssistCenter.banner(app))
    }

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter") // mirrors the native signatures
    @Implements(Framework::class)
    object Core {
        /** One camera at 1 km, the car just before it: inside its zone. */
        @JvmStatic
        @Implementation
        fun nativeGetRouteSpeedCameras() = doubleArrayOf(1_000.0, 0.0, 0.0, 0.0, 80.0)

        @JvmStatic
        @Implementation
        fun nativeGetRouteDistanceFromBeginM() = 950.0
    }

    @Suppress("UnusedParameter")
    @Implements(MapManager::class)
    object Maps {
        var country = ""

        @JvmStatic
        @Implementation
        fun nativeFindCountry(lat: Double, lon: Double): String = country
    }
}
