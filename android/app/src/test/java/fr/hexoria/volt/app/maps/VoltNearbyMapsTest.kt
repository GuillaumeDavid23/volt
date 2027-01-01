package fr.hexoria.volt.app.maps

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.downloader.UpdateInfo
import app.organicmaps.sdk.util.ConnectionState
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.testers.TesterStore
import java.net.HttpURLConnection
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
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
    @Config(qualifiers = "fr")
    fun oneRegionIsNotSaidInThePlural() {
        val resources = RuntimeEnvironment.getApplication().resources
        for (text in listOf(
            R.plurals.volt_nearby_found,
            R.plurals.volt_nearby_coming,
            R.plurals.volt_nearby_all_present,
        )) {
            val one = resources.getQuantityString(text, 1, 1, 25, 0)
            assertTrue(one, one.startsWith("1 région à moins de 25 km"))
            val two = resources.getQuantityString(text, 2, 2, 25, 1)
            assertTrue(two, "2 régions à moins de 25 km" in two)
        }
    }

    /** Without any position, the maps named by the invitation are there, ticked, and only the button asks for them. */
    @Test
    fun theInvitationProposesItsMaps() {
        TesterStore(app).departments = listOf("80", "59")
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val screen = VoltNearbyMapsFragment()
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
        val list = screen.requireView().findViewById<ViewGroup>(R.id.volt_nearby_list)
        assertEquals("a title and three maps", 4, list.childCount)
        val row = list.getChildAt(1)
        assertTrue(row.findViewById<CheckBox>(R.id.volt_nearby_row_check).isChecked)
        val detail = row.findViewById<TextView>(R.id.volt_nearby_row_detail).text
        assertTrue("$detail", app.getString(R.string.volt_nearby_proposed) in detail)
        assertEquals(
            app.getString(R.string.volt_nearby_no_location),
            screen.requireView().findViewById<TextView>(R.id.volt_nearby_status).text,
        )
        assertTrue(screen.requireView().findViewById<View>(R.id.volt_nearby_locate).isEnabled)
        a.pause().stop().destroy() // its listeners would outlive the fake core
    }

    /** The figure on the menu counted maps to update far away, that no radius of this screen could show. */
    @Test
    @Config(shadows = [VoltOfflineDownloadTest.Regions::class])
    fun theMapsToUpdateFarAwayAreOffered() {
        val core = mocks.last()
        fun item(name: String, maps: Int, state: Int) = CountryItem(name).apply {
            totalChildCount = maps
            status = state
        }
        core.`when`<String> { MapManager.nativeGetRoot() }.thenReturn("Countries")
        core.`when`<UpdateInfo> { MapManager.nativeGetUpdateInfo(null) }.thenReturn(UpdateInfo(2, 9L))
        core.`when`<Unit> {
            MapManager.nativeListItems(any(), anyDouble(), anyDouble(), anyBoolean(), anyBoolean(), any())
        }.thenAnswer { call ->
            call.getArgument<MutableList<CountryItem>>(5) += when (call.getArgument<String>(0)) {
                "Countries" -> listOf(item("France", 3, CountryItem.STATUS_UPDATABLE))

                else -> listOf(
                    item("Old_1", 1, CountryItem.STATUS_UPDATABLE),
                    item("Old_2", 1, CountryItem.STATUS_UPDATABLE),
                    item("Current", 1, CountryItem.STATUS_DONE),
                )
            }
        }
        core.`when`<Unit> { MapManager.nativeGetAttributes(any()) }.thenAnswer { call ->
            call.getArgument<CountryItem>(0).run {
                status = if (id.startsWith("Old")) CountryItem.STATUS_UPDATABLE else CountryItem.STATUS_DONE
            }
        }
        val (a, screen) = openHoursLater(3)
        val list = screen.requireView().findViewById<ViewGroup>(R.id.volt_nearby_list)
        val rows = (0 until list.childCount).mapNotNull {
            list.getChildAt(it).findViewById<TextView>(R.id.volt_nearby_row_detail)?.text?.toString()
        }
        assertEquals("$rows", 2, rows.count { it.startsWith(app.getString(R.string.volt_nearby_elsewhere)) })
        val status = screen.requireView().findViewById<TextView>(R.id.volt_nearby_status).text
        val said = app.resources.getQuantityString(R.plurals.volt_nearby_elsewhere_updates, 2, 2)
        assertTrue("$status", said in status)
        assertTrue(screen.requireView().findViewById<View>(R.id.volt_nearby_download).hasOnClickListeners())
        a.pause().stop().destroy()
    }

    /** 27/12: a first launch without a code read « for testers » before choosing any map. */
    @Test
    fun theChoiceOfMapsSpeaksOfARefusalOnlyToATester() {
        TesterStore(app).departments = listOf("80")
        val connection = mock(HttpURLConnection::class.java)
        `when`(connection.responseCode).thenReturn(HttpURLConnection.HTTP_UNAUTHORIZED)
        VoltDataManager.worker = java.util.concurrent.Executor { it.run() }
        VoltDataManager.openConnection = { connection }
        VoltDataManager.setCatalogUrl(app, "http://10.0.2.2:8788/catalog.json")
        fun summary(): String {
            val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            a.get().setTheme(R.style.MwmTheme)
            val screen = VoltNearbyMapsFragment()
            a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
            idle(1000)
            assertEquals(VoltDataManager.ACCESS_DENIED, VoltDataManager.state.lastError)
            val text = screen.requireView().findViewById<TextView>(R.id.volt_nearby_summary)
            assertEquals(View.VISIBLE, text.visibility)
            return text.text.toString().also { a.pause().stop().destroy() }
        }
        val alone = summary()
        assertFalse(alone, app.getString(R.string.volt_offline_search_denied) in alone)
        TesterStore(app).device = "d-1"
        val tester = summary()
        assertTrue(tester, app.getString(R.string.volt_offline_search_refused) in tester)
    }

    @Test
    fun withoutLocationOneButtonTurnsItOn() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val screen = VoltNearbyMapsFragment()
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
        val locate = screen.requireView().findViewById<View>(R.id.volt_nearby_locate)
        assertEquals(View.VISIBLE, locate.visibility)
        assertEquals(app.getString(R.string.volt_nearby_allow_location), (locate as Button).text)
        locate.performClick()
        val asked = shadowOf(a.get()).lastRequestedPermission.requestedPermissions
        assertTrue(ACCESS_FINE_LOCATION in asked)
        shadowOf(app).grantPermissions(*asked)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        a.pause().stop().start().resume()
        assertEquals("the position is being looked for", View.GONE, locate.visibility)
        verify(app.locationHelper).start()
    }

    /** A position from [hours] ago, the screen opened on it, and its status text once the regions are there. */
    private fun openHoursLater(hours: Int): Pair<ActivityController<AppCompatActivity>, Fragment> {
        idle(Duration.ofHours(hours + 1L).toMillis())
        `when`(app.locationHelper.savedLocation).thenReturn(
            Location("test").apply {
                latitude = 49.89
                longitude = 2.29
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - Duration.ofHours(hours.toLong()).toNanos()
            },
        )
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val screen = VoltNearbyMapsFragment()
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
        val list = screen.requireView().findViewById<ViewGroup>(R.id.volt_nearby_list)
        val until = System.currentTimeMillis() + 10_000
        do idle(10) while (list.childCount == 0 && System.currentTimeMillis() < until)
        val said = screen.requireView().findViewById<TextView>(R.id.volt_nearby_status).text.lines()
        val age = app.getString(R.string.volt_age_h, hours)
        assertEquals(app.getString(R.string.volt_nearby_last_position, age), said[0])
        return a to screen
    }

    /** Location refused, then off: the maps stay offered around the last position, said to be old. */
    @Test
    @Config(shadows = [VoltOfflineDownloadTest.Regions::class])
    fun anOldPositionIsSaidWithWhatIsMissing() {
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(false)
        val (a, screen) = openHoursLater(3)
        val locate = screen.requireView().findViewById<Button>(R.id.volt_nearby_locate)
        assertEquals(View.VISIBLE, locate.visibility)
        assertEquals(app.getString(R.string.volt_nearby_allow_location), locate.text)

        locate.performClick()
        shadowOf(app).grantPermissions(*shadowOf(a.get()).lastRequestedPermission.requestedPermissions)
        a.pause().stop().start().resume()
        assertEquals(View.VISIBLE, locate.visibility)
        assertEquals(app.getString(R.string.volt_nearby_locate), locate.text)
    }

    @Test
    @Config(shadows = [VoltOfflineDownloadTest.Regions::class])
    fun anOldPositionIsAskedAgainWhenItCanBe() {
        shadowOf(app).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        shadowOf(app.getSystemService(LocationManager::class.java)).setLocationEnabled(true)
        val (_, screen) = openHoursLater(3)
        assertEquals(View.GONE, screen.requireView().findViewById<View>(R.id.volt_nearby_locate).visibility)
        verify(app.locationHelper).start()
    }

    /** Campaign of 25/12: « 6 s ago » was still shown a minute later. */
    @Test
    @Config(shadows = [VoltOfflineDownloadTest.Regions::class])
    fun theAgeOfThePositionGrowsWhileTheScreenIsOpen() {
        val (a, screen) = openHoursLater(3)
        val list = screen.requireView().findViewById<ViewGroup>(R.id.volt_nearby_list)
        val row = list.getChildAt(1)
        idle(Duration.ofHours(1).toMillis())
        val status = screen.requireView().findViewById<TextView>(R.id.volt_nearby_status)
        val said = app.getString(R.string.volt_nearby_last_position, app.getString(R.string.volt_age_h, 4))
        assertEquals(said, status.text.lines()[0])
        assertTrue("the list is left as it is", list.getChildAt(1) === row)
        a.pause().stop()
        idle(Duration.ofHours(1).toMillis())
        assertEquals("nothing runs behind", said, status.text.lines()[0])
    }
}
