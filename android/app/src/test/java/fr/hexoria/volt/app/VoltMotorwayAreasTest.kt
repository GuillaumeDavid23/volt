package fr.hexoria.volt.app

import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.util.StringUtils
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.ev.announce.AnnouncementResult
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** A motorway area on a long trip, from the map to the line on screen and the voice. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "fr",
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [
        VoltMotorwayAreasTest.Core::class,
        VoltMotorwayAreasTest.Units::class,
        VoltNavigationServiceTest.Settings::class,
        VoltNavigationServiceTest.Sdk::class,
    ],
)
class VoltMotorwayAreasTest {
    private val app = RuntimeEnvironment.getApplication()
    private val statics = ArrayList<MockedStatic<*>>()
    private val said = ArrayList<String>()

    @Before
    fun navigate() {
        statics += mockStatic(Logger::class.java)
        val routing = mock(RoutingController::class.java)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        val controller = mockStatic(RoutingController::class.java)
        controller.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        statics += controller
        `when`(MwmApplication.from(app).locationHelper.savedLocation)
            .thenReturn(Location(LocationManager.GPS_PROVIDER))
        DriverAnnouncements.register { announcement, _ ->
            said += announcement.text
            AnnouncementResult.QUEUED
        }
        VoltMotorwayAreas.worker = { it.run() }
        Core.detourS = 60.0
        Core.passedM = 0.0
        VoltMotorwayAreas.reset()
    }

    @After
    fun close() {
        VoltMotorwayAreas.reset()
        DriverAnnouncements.register(null)
        statics.forEach { it.close() }
    }

    private fun drive(km: Double, leftH: Double = 3.0): String? {
        Core.passedM = km * 1_000
        val info = mock(RoutingInfo::class.java)
        RoutingInfo::class.java.getField("totalTimeInSeconds").also { it.isAccessible = true }
            .setInt(info, (leftH * 3_600).toInt())
        // The search answers through the main thread, then the next position uses it.
        repeat(2) {
            VoltMotorwayAreas.onNavigationUpdate(app, info)
            shadowOf(Looper.getMainLooper()).idle()
        }
        VoltMotorwayAreas.onNavigationUpdate(app, info)
        return VoltMotorwayAreas.banner(app)
    }

    @Test
    fun theAreaIsShownAndSaidOnceWithWhatIsThere() {
        assertNull(drive(km = 5.0))
        assertEquals("Aire du Lac · 10\u00a0km\nRestauration · carburant · toilettes", drive(km = 20.0))
        drive(km = 22.0)
        assertEquals(listOf("Aire du Lac dans 10 kilomètres, avec restauration, carburant et toilettes"), said)
        assertNull(drive(km = 29.8))
    }

    @Test
    fun nothingOnAShortTripNorOnceSwitchedOff() {
        assertNull(drive(km = 20.0, leftH = 1.5))
        PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean(VoltMotorwayAreas.KEY, false) }
        assertNull(drive(km = 20.0))
        assertTrue(said.isEmpty())
    }

    @Test
    fun aLongTripStaysOneNearItsEnd() {
        drive(km = 5.0)
        assertEquals("Aire du Lac · 9\u00a0km\nRestauration · carburant · toilettes", drive(km = 21.0, leftH = 0.8))
    }

    @Test
    fun theAreaOfTheOtherCarriagewayIsNeverTold() {
        Core.detourS = 1_200.0
        assertNull(drive(km = 21.0))
        assertTrue(said.isEmpty())
    }

    @Suppress("UnusedParameter", "FunctionOnlyReturningConstant") // mirrors the native signatures
    @Implements(Framework::class)
    object Core {
        private const val M_PER_DEG = 111_195.0
        var passedM = 0.0
        var detourS = 0.0

        @JvmStatic
        @Implementation
        fun nativeGetRouteDistanceFromBeginM() = passedM

        /** 300 km due east at 120 km/h, one point per kilometre. */
        @JvmStatic
        @Implementation
        fun nativeGetRouteEnergyProfile(): DoubleArray = (0..300).flatMap {
            listOf(0.0, it * 1_000 / M_PER_DEG, it * 1_000.0, it * 30.0, Double.NaN)
        }.toDoubleArray()

        @JvmStatic
        @Implementation
        fun nativeGetRoutePoints(): Array<RouteMarkData> = emptyArray()

        /** One service area at 30 km, whatever the stretch asked. */
        @JvmStatic
        @Implementation
        fun nativeVoltMotorwayAreasAlong(latLon: DoubleArray): Array<String> {
            val fromM = latLon[1] * M_PER_DEG
            return arrayOf("${30_000 - fromM};-0.001;${30_000 / M_PER_DEG};200.0;1;7;Aire du Lac")
        }

        @JvmStatic
        @Implementation
        fun nativeVoltRequestStationAccess(latLonRouteM: DoubleArray, budgetS: Double) = 1L

        @JvmStatic
        @Implementation
        fun nativeVoltTakeStationAccess(requestId: Long, waitS: Double) = doubleArrayOf(0.0, detourS, 0.0)
    }

    @Implements(StringUtils::class)
    object Units {
        @JvmStatic
        @Implementation
        fun nativeFormatDistance(meters: Double) =
            Distance(meters / 1_000, (meters / 1_000).toInt().toString(), Distance.Units.Kilometers.ordinal.toByte())
    }
}
