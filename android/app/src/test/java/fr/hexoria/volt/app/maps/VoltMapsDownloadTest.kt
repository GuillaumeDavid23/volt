package fr.hexoria.volt.app.maps

import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.downloader.R as DownloaderR
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.ConnectionState
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetworkInfo

/** The maps of a trip arrive whatever becomes of the sheet: closed, or gone with its screen when the phone turns. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltMapsDownloadTest {
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val callbacks = mutableListOf<MapManager.StorageCallback>()
    private var there = false
    private var size = 900L shl 20
    private var mobileAccepted = true
    private val screens = mutableListOf<ActivityController<AppCompatActivity>>()

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isPlanning).thenReturn(true)
        goTo(48.0)
        mockStatic(MapManagerHelper::class.java).also { mocks += it }
            .`when`<Boolean> { MapManagerHelper.warnOn3g(any(), anyLong(), any()) }.thenAnswer {
                if (mobileAccepted) it.getArgument<Runnable>(2).run()
                !mobileAccepted
            }
        ConnectionState.INSTANCE.initialize(RuntimeEnvironment.getApplication())
        network(ConnectivityManager.TYPE_WIFI)
        val maps = mockStatic(MapManager::class.java).also { mocks += it }
        maps.`when`<Long> { MapManager.nativeGetRemainingDownloadSize(any(), anyBoolean()) }.thenAnswer { size }
        maps.`when`<Unit> { MapManager.nativeGetAttributes(any()) }.thenAnswer {
            it.getArgument<CountryItem>(0).run { name = id }
        }
        maps.`when`<LongArray> { MapManager.getOverallProgressBytes(any()) }.thenReturn(longArrayOf(0, 0))
        maps.`when`<Boolean> { MapManager.nativeHasLatestVersion(any()) }.thenAnswer { there }
        maps.`when`<Int> { MapManager.nativeSubscribe(any()) }.thenAnswer {
            callbacks += it.getArgument<MapManager.StorageCallback>(0)
            callbacks.size
        }
    }

    private var core: MockedStatic<Framework>? = null

    @Suppress("DEPRECATION")
    private fun network(type: Int) = shadowOf(
        RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager::class.java),
    ).setActiveNetworkInfo(
        ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, NetworkInfo.State.CONNECTED),
    )

    private fun goTo(lat: Double) {
        val points = arrayOf(RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, lat, 5.0))
        val mock = core ?: mockStatic(Framework::class.java).also {
            core = it
            mocks += it
        }
        mock.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(points)
    }

    @After
    fun tearDown() {
        // Whatever is left belongs to no trip any more: forgotten, the holder is one per process.
        `when`(routing.isPlanning).thenReturn(false)
        fail()
        screen()
        screens.forEach { it.destroy() }
        mocks.asReversed().forEach { it.close() }
    }

    private fun screen(): AppCompatActivity {
        val c = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
        screens += c
        return c.setup().get().also { VoltMapsDownload.onShown(it) }
    }

    private fun turn(): AppCompatActivity {
        screens.last().pause().stop().destroy()
        screens.removeAt(screens.lastIndex)
        return screen()
    }

    private fun ask(activity: AppCompatActivity, map: String = "Lille") =
        assertTrue(VoltMapsDownload.showIfMapsMissing(activity, ResultCodes.NEED_MORE_MAPS, arrayOf(map)))

    private fun press(id: Int) = sheet().findViewById<View>(id)!!.performClick().also { idle() }

    private fun sheet() = ShadowDialog.getLatestDialog()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tell(status: Int, error: Int = 0) {
        callbacks.lastOrNull()?.onStatusChanged(listOf(MapManager.StorageCallbackData("Lille", status, error, true)))
        idle()
    }

    private fun arrive() {
        there = true
        tell(CountryItem.STATUS_DONE)
    }

    private fun fail() = tell(CountryItem.STATUS_FAILED)

    @Test
    fun closingTheSheetDoesNotLoseTheRoute() {
        ask(screen())
        press(R.id.volt_maps_dl_main)
        press(R.id.volt_maps_dl_second)
        assertFalse(sheet().isShowing)
        verify(routing, never()).checkAndBuildRoute()
        arrive()
        verify(routing, times(1)).checkAndBuildRoute()
    }

    @Test
    fun theSheetComesBackOnATurnedScreen() {
        ask(screen())
        press(R.id.volt_maps_dl_main)
        val before = sheet()
        turn()
        assertFalse(before.isShowing)
        assertNotSame(before, sheet())
        assertTrue(sheet().isShowing)
        arrive()
        assertFalse(sheet().isShowing)
        verify(routing, times(1)).checkAndBuildRoute()
    }

    @Test
    fun aFailureOutOfSightOpensTheSheetAgain() {
        ask(screen())
        press(R.id.volt_maps_dl_main)
        press(R.id.volt_maps_dl_second)
        val closed = sheet()
        fail()
        assertNotSame(closed, sheet())
        assertTrue(sheet().isShowing)
    }

    /** A full phone is not « no connection? ». */
    @Test
    fun aMapThatCannotBeWrittenIsSaidOnTheSheet() {
        val activity = screen()
        ask(activity)
        press(R.id.volt_maps_dl_main)
        tell(CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        val said = sheet().findViewById<TextView>(R.id.volt_maps_dl_progress)!!.text.toString()
        assertEquals(activity.getString(DownloaderR.string.volt_maps_write_failed), said)
    }

    /** « Plus tard » : the reminder explains why the trip cannot start, on the next screen too. */
    @Test
    fun theReminderComesBackOnATurnedScreen() {
        ask(screen())
        press(R.id.volt_maps_dl_second)
        fun reminded(a: AppCompatActivity) = a.findViewById<View>(com.google.android.material.R.id.snackbar_text)
        idle()
        assertTrue(reminded(screens.last().get()) != null)
        val turned = turn()
        idle()
        assertTrue(reminded(turned) != null)
    }

    /** A little more map for a trip already accepted: silent on Wi-Fi, asked on mobile data. */
    @Test
    fun moreMapsAreAskedForOnMobileData() {
        size = 50L shl 20
        val screen = screen()
        ask(screen)
        press(R.id.volt_maps_dl_main)
        ask(screen, "Amiens")
        assertFalse(sheet().isShowing)
        assertEquals(2, callbacks.size)

        network(ConnectivityManager.TYPE_MOBILE)
        ask(screen, "Calais")
        assertTrue(sheet().isShowing)
        assertEquals("nothing is downloaded before the answer", 2, callbacks.size)
        press(R.id.volt_maps_dl_main)
        assertEquals(3, callbacks.size)
    }

    @Test
    fun mobileDataRefusedStartsNothing() {
        mobileAccepted = false
        ask(screen())
        press(R.id.volt_maps_dl_main)
        assertTrue(callbacks.isEmpty())
        assertTrue(sheet().isShowing)
    }

    @Test
    fun anotherTripMeanwhileIsNotRebuilt() {
        ask(screen())
        press(R.id.volt_maps_dl_main)
        press(R.id.volt_maps_dl_second)
        goTo(49.0)
        arrive()
        verify(routing, never()).checkAndBuildRoute()
        assertEquals(1, callbacks.size)
    }
}
