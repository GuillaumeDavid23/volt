package fr.hexoria.volt.app

import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.hexoria.volt.app.maps.VoltMapsDownload
import fr.hexoria.volt.app.ui.VoltBatteryPicker
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** On a small phone in landscape the actions of the bottom sheets are on screen as soon as they open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w640dp-h360dp-land-xhdpi",
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltSheetsLandscapeTest {
    private var core: MockedStatic<MapManager>? = null
    private var engine: MockedStatic<Framework>? = null

    @After
    fun tearDown() {
        ShadowDialog.getLatestDialog()?.dismiss()
        core?.close()
        engine?.close()
    }

    private fun activity(): AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun showMaps(vararg names: String) {
        val mock = mockStatic(MapManager::class.java).also { core = it }
        mockStatic(Framework::class.java).also { engine = it }
            .`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        mock.`when`<Long> { MapManager.nativeGetRemainingDownloadSize(any(), anyBoolean()) }.thenReturn(52L shl 20)
        mock.`when`<Unit> { MapManager.nativeGetAttributes(any()) }.thenAnswer {
            it.getArgument<CountryItem>(0).run { name = id }
        }
        assertTrue(VoltMapsDownload.showIfMapsMissing(activity(), ResultCodes.NEED_MORE_MAPS, arrayOf(*names)))
    }

    /** Each view is entirely inside the window, at a size a finger can press. */
    private fun assertOnScreen(vararg ids: Int) {
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as BottomSheetDialog
        val window = dialog.window!!.decorView
        val touch = (40 * window.resources.displayMetrics.density).toInt()
        ids.forEach { id ->
            val view = dialog.findViewById<View>(id)!!
            val at = IntArray(2).also(view::getLocationInWindow)
            val name = view.resources.getResourceEntryName(id)
            assertTrue("$name: ${at[1]} + ${view.height} of ${window.height}", at[1] >= 0)
            assertTrue("$name: ${at[1]} + ${view.height} of ${window.height}", at[1] + view.height <= window.height)
            assertTrue("$name: ${view.height} high", view.height >= touch)
        }
    }

    @Test
    fun missingMaps() {
        showMaps("Lille")
        assertOnScreen(R.id.volt_maps_dl_main, R.id.volt_maps_dl_second)
    }

    @Test
    fun missingMapsInLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        showMaps("Nord-Pas-de-Calais, Lille", "Haute-Normandie, Rouen", "Champagne-Ardenne, Reims")
        assertOnScreen(R.id.volt_maps_dl_main, R.id.volt_maps_dl_second)
        val text = ShadowDialog.getLatestDialog().findViewById<View>(R.id.volt_maps_dl_note)
        val scroll = text.parent.parent as View
        assertTrue("the text can be scrolled", scroll.height > 0 && scroll.canScrollVertically(1))
    }

    @Test
    fun batteryLevel() {
        VoltBatteryPicker.show(activity()) {}
        assertOnScreen(R.id.volt_battery_picker_ok)
    }

    @Test
    fun batteryLevelInLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        VoltBatteryPicker.show(activity()) {}
        assertOnScreen(R.id.volt_battery_picker_ok)
    }
}
