package fr.hexoria.volt.app

import android.Manifest
import android.app.Application
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import app.organicmaps.sdk.Map as EngineMap
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.sdk.location.SensorHelper
import app.organicmaps.sdk.location.TrackRecorder
import app.organicmaps.sdk.util.NetworkPolicy
import fr.hexoria.volt.app.VoltSimulatedPosition.Place
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** The position of adb is the only one the app hears, and the phone keeps its own. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    shadows = [VoltSimulatedPositionTest.Engine::class, VoltSimulatedPositionTest.Tracks::class],
)
class VoltSimulatedPositionTest {
    @Implements(LocationState::class, isInAndroidSdk = false)
    object Engine {
        val heard = mutableListOf<Triple<Double, Float, Float>>()

        @JvmStatic
        @Implementation
        @Suppress("LongParameterList", "UnusedParameter")
        fun nativeLocationUpdated(
            time: Long,
            lat: Double,
            lon: Double,
            accuracy: Float,
            altitude: Double,
            verticalAccuracy: Float,
            speed: Float,
            bearing: Float,
        ) {
            heard += Triple(lat, speed, bearing)
        }
    }

    @Implements(TrackRecorder::class, isInAndroidSdk = false)
    object Tracks {
        @JvmStatic
        @Implementation
        @Suppress("FunctionOnlyReturningConstant")
        fun nativeIsTrackRecordingEnabled() = false
    }

    private val app = RuntimeEnvironment.getApplication()
    private val phone = app.getSystemService(LocationManager::class.java)
    private val helper by lazy { LocationHelper(app, mock(SensorHelper::class.java)) }
    private val native = listOf(mockStatic(NetworkPolicy::class.java), mockStatic(EngineMap::class.java))
    private var ready = true
    private val position by lazy { VoltSimulatedPosition(helper) { ready } }

    @Before
    fun setUp() {
        Engine.heard.clear()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        shadowOf(phone).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    @After
    fun tearDown() {
        position.off()
        helper.stop()
        native.forEach { it.close() }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun realFix() {
        val real = Location(LocationManager.GPS_PROVIDER)
        real.latitude = REAL_LAT
        real.accuracy = 1f
        real.time = System.currentTimeMillis()
        real.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        shadowOf(phone).simulateLocation(real)
        idle(1)
    }

    private fun latitudes() = Engine.heard.map { it.first }.distinct()

    @Test
    fun theRealPositionIsCutThenGivenBack() {
        helper.start()
        realFix()
        assertEquals("the real position is heard before", listOf(REAL_LAT), latitudes())
        Engine.heard.clear()
        assertTrue(position.put(Place(49.0, 2.0, 0f)))
        idle(2000)
        realFix()
        assertEquals(listOf(49.0), latitudes())
        assertEquals("the phone itself has not moved", REAL_LAT, phone.getLastKnownLocation("gps")!!.latitude, 0.0)
        assertTrue(position.off())
        assertFalse(position.off())
        Engine.heard.clear()
        idle(4000) // the phone gives one fix every three seconds at rest
        realFix()
        assertEquals(listOf(REAL_LAT), latitudes())
    }

    @Test
    fun aCarNoLongerDrivenStandsStillWhereItIs() {
        position.put(Place(49.0, 2.0, 10f))
        idle(900)
        position.put(Place(49.001, 2.0, 10f))
        assertEquals(Triple(49.001, 10f, 0f), Engine.heard.last())
        idle(5000)
        assertEquals(Triple(49.001, 0f, 0f), Engine.heard.last())
        assertTrue("one a second", Engine.heard.size >= 6)
    }

    @Test
    fun aTunnelHasNoPositionAtAll() {
        assertFalse("nothing to silence", position.silence())
        position.put(Place(49.0, 2.0, 0f))
        assertTrue(position.silence())
        Engine.heard.clear()
        realFix()
        idle(5000)
        assertEquals(emptyList<Double>(), latitudes())
        position.put(Place(49.1, 2.0, 0f))
        assertEquals(listOf(49.1), latitudes())
    }

    /** Sent before the app is open: nothing reaches the engine, nor the real position, until it is there. */
    @Test
    fun itWaitsForTheEngine() {
        ready = false
        position.put(Place(49.0, 2.0, 0f))
        realFix()
        idle(3000)
        assertEquals(emptyList<Double>(), latitudes())
        ready = true
        idle(1000)
        assertEquals(listOf(49.0), latitudes())
    }

    @Test
    fun itSurvivesTheScreensThatStopAndStartThePosition() {
        position.put(Place(49.0, 2.0, 0f))
        helper.stop()
        helper.reloadProvider()
        helper.start()
        Engine.heard.clear()
        realFix()
        idle(2000)
        assertEquals(listOf(49.0), latitudes())
    }

    @Test
    fun neverTwoSimulationsAtOnce() {
        helper.startNavigationSimulation(emptyArray())
        assertFalse(position.put(Place(49.0, 2.0, 0f)))
        idle(2000)
        assertEquals(emptyList<Double>(), latitudes())
        helper.stopNavigationSimulation()
        assertTrue(position.put(Place(49.0, 2.0, 0f)))
    }

    @Test
    fun onlyAPlaceIsTaken() {
        assertEquals(Place(49.5, -2.25, 0f), VoltSimulatedPosition.place("49.5, -2.25", -1f))
        assertEquals(15.4f, VoltSimulatedPosition.place("49.5,2", 30f)!!.speedMps, 0.1f)
        for (wrong in listOf("", "49.5", "49.5,2,1", "north,2", "91,2", "49,181", "NaN,2")) {
            assertNull(wrong, VoltSimulatedPosition.place(wrong, 0f))
        }
    }

    private companion object {
        const val REAL_LAT = 10.0
    }
}
