package fr.hexoria.volt.app.maps

import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.util.ConnectionState
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.data.VoltDataManager
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The screen « Maps around you » with a fake core: what the user chose, and the way to a position. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltNearbyMapsTest {
    private val app = RuntimeEnvironment.getApplication() as MwmApplication
    private val mocks = mutableListOf<MockedStatic<*>>()

    @Before
    fun setUp() {
        ConnectionState.INSTANCE.initialize(app)
        VoltDataManager.worker = java.util.concurrent.Executor { } // no server
        mockStatic(Framework::class.java).also { mocks += it }
            .`when`<String> { Framework.nativeGetWritableDir() }.thenReturn(app.filesDir.path)
        val core = mockStatic(MapManager::class.java).also { mocks += it }
        core.`when`<Array<String>> { MapManager.nativeGetNamesOutsideTheList() }.thenReturn(emptyArray<String>())
        core.`when`<Unit> { MapManager.nativeGetAttributes(any()) }.thenAnswer { call ->
            call.getArgument<CountryItem>(0).run { status = CountryItem.STATUS_DOWNLOADABLE }
        }
    }

    @After
    fun tearDown() {
        VoltDataManager.resetForTests()
        mocks.forEach { it.close() }
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Turning the phone or trying another radius must not tick again what was unticked: it would be downloaded. */
    @Test
    @Config(shadows = [VoltOfflineDownloadTest.Regions::class])
    fun whatWasUntickedStaysUnticked() {
        val location = Location("test").apply {
            latitude = 49.89
            longitude = 2.29
        }
        `when`(app.locationHelper.savedLocation).thenReturn(location)
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        a.setup().get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, VoltNearbyMapsFragment()).commitNow()

        fun screen() = a.get().supportFragmentManager.fragments.single().requireView()

        fun box(): CheckBox {
            val list = screen().findViewById<ViewGroup>(R.id.volt_nearby_list)
            val until = System.currentTimeMillis() + 10_000
            do idle(10) while (list.childCount == 0 && System.currentTimeMillis() < until)
            return list.getChildAt(1).findViewById(R.id.volt_nearby_row_check)
        }
        assertTrue("the region of the car is proposed", box().isChecked)
        box().performClick()
        assertFalse(box().isChecked)
        screen().findViewById<View>(R.id.volt_nearby_50).performClick()
        assertFalse("another radius", box().isChecked)
        a.recreate()
        assertFalse("turned", box().isChecked)
        assertFalse(screen().findViewById<View>(R.id.volt_nearby_download).isEnabled)
    }

    @Test
    fun withoutLocationOneButtonTurnsItOn() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val screen = VoltNearbyMapsFragment()
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
        val locate = screen.requireView().findViewById<View>(R.id.volt_nearby_locate)
        assertEquals(View.VISIBLE, locate.visibility)
        locate.performClick()
        val asked = shadowOf(a.get()).lastRequestedPermission.requestedPermissions
        assertTrue(android.Manifest.permission.ACCESS_FINE_LOCATION in asked)
        shadowOf(app).grantPermissions(*asked)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        a.pause().stop().start().resume()
        assertEquals("the position is being looked for", View.GONE, locate.visibility)
        verify(app.locationHelper).start()
    }
}
