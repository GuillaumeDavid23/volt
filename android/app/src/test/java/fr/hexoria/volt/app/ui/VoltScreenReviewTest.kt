package fr.hexoria.volt.app.ui

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.text.Spanned
import android.text.style.URLSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.graphics.createBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.search.VoltSearchCategories
import fr.hexoria.volt.ev.garage.CatalogSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The defects seen on the emulator during the screen by screen review of Alpha 6.1 (candidate c155733c). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltScreenReviewTest {
    private fun activity(): AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java).run {
        get().setTheme(R.style.MwmTheme)
        create().get()
    }

    private fun strip(tappable: Int): View {
        val activity = activity()
        VoltButtonBar.under(activity)
        val strip = activity.findViewById<View>(R.id.volt_button_bar)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 72))
            .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, 0, 0, tappable))
            .build()
        ViewCompat.dispatchApplyWindowInsets(strip, insets)
        return strip
    }

    @Test
    fun rowsDoNotShowBehindTheThreeButtons() = assertEquals(144, strip(144).layoutParams.height)

    @Test
    fun nothingShowsThroughTheButtonBar() = listOf(R.color.volt_bg, R.color.volt_surface).forEach {
        assertEquals(255, Color.alpha(ContextCompat.getColor(activity(), it)))
    }

    @Test
    @Config(qualifiers = "fr-w360dp")
    fun aLongTitleIsReadToItsEnd() {
        val dialog = MaterialAlertDialogBuilder(activity(), R.style.MwmTheme_AlertDialog)
            .setTitle(R.string.p2p_only_from_current)
            .setMessage(R.string.p2p_reroute_from_current)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
        shadowOf(Looper.getMainLooper()).idle()
        val title = dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)!!
        assertTrue(title.lineCount in 2..title.maxLines)
        assertEquals(0, title.layout.getEllipsisCount(title.lineCount - 1))
    }

    @Test
    fun gesturesKeepTheWholeScreen() = assertEquals(0, strip(0).layoutParams.height)

    @Test
    @Config(qualifiers = "night")
    fun aTickedBoxIsSeenAtNight() {
        val activity = activity()
        val row = LayoutInflater.from(activity).inflate(R.layout.volt_nearby_map_row, FrameLayout(activity), false)
        val box = row.findViewById<CheckBox>(R.id.volt_nearby_row_check)
        val ticked = box.buttonTintList!!.getColorForState(
            intArrayOf(android.R.attr.state_checked, android.R.attr.state_enabled),
            0,
        )
        assertEquals(ContextCompat.getColor(activity, R.color.volt_brand), ticked)
    }

    @Test
    @Config(qualifiers = "night")
    fun aRaisedPanelKeepsOurNightColour() {
        val activity = activity()
        val surface = ContextCompat.getColor(activity, R.color.volt_surface)
        val panel = MaterialShapeDrawable.createWithElevationOverlay(activity, 48f).apply {
            fillColor = ColorStateList.valueOf(surface)
            setBounds(0, 0, 100, 100)
        }
        val image = createBitmap(100, 100)
        panel.draw(Canvas(image))
        assertEquals(surface, image.getPixel(50, 50))
    }

    private fun sheetStrip(): Boolean {
        val dialog = BottomSheetDialog(activity())
        val theme = dialog.context.theme
        val value = TypedValue()
        assertTrue(theme.resolveAttribute(android.R.attr.enforceNavigationBarContrast, value, true))
        assertEquals(0, value.data)
        assertTrue(theme.resolveAttribute(android.R.attr.windowLightNavigationBar, value, true))
        return value.data != 0
    }

    @Test
    fun aSheetGoesDownToTheEdgeByDay() = assertTrue(sheetStrip())

    @Test
    @Config(qualifiers = "night")
    fun aSheetGoesDownToTheEdgeAtNight() = assertTrue(!sheetStrip())

    /** The state left by the screen of the day, then the same window at night. */
    @Test
    @Config(qualifiers = "night")
    fun theClockIsReadableAfterTheSwitchToTheNight() {
        val activity = activity()
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.isAppearanceLightStatusBars = true
        bars.isAppearanceLightNavigationBars = true
        VoltButtonBar.systemIcons(activity)
        assertTrue(!bars.isAppearanceLightStatusBars)
        assertTrue(!bars.isAppearanceLightNavigationBars)
    }

    @Test
    fun chargingComesFirstAmongTheCategories() {
        val keys = VoltSearchCategories.withCharging(arrayOf("category_eat", "category_fuel"))
        assertEquals(listOf(VoltSearchCategories.CHARGING, "category_eat", "category_fuel"), keys.toList())
        // CategoriesAdapter finds both by name, and throws when one is missing.
        val activity = activity()
        val icon = activity.resources.getIdentifier("ic_" + keys[0], "drawable", activity.packageName)
        assertNotNull(ContextCompat.getDrawable(activity, icon))
        assertNotEquals(0, activity.resources.getIdentifier(keys[0], "string", activity.packageName))
    }

    @Test
    fun sourcesAreNamedAndLinked() {
        val url = "https://example.org/a-long-address"
        val text = VoltVehiclePicker.credit(activity(), listOf(CatalogSource("OpenEV Data", "CDLA", url)))
        assertTrue(text.contains("OpenEV Data (CDLA)"))
        assertTrue(!text.contains("https://"))
        assertEquals(url, (text as Spanned).getSpans(0, text.length, URLSpan::class.java).single().url)
    }

    @Test
    fun aScreenMadeAgainKeepsItsPlace() {
        val activity = activity()
        // A scroll position is saved by id: without one, the switch to the night went back to the top.
        listOf(
            R.layout.volt_screen_about,
            R.layout.volt_screen_charging,
            R.layout.volt_screen_garage,
            R.layout.volt_screen_nearby_maps,
            R.layout.volt_screen_obd,
            R.layout.volt_screen_places,
            R.layout.volt_screen_vehicle,
        ).forEach {
            val root = LayoutInflater.from(activity).inflate(it, FrameLayout(activity), false) as ViewGroup
            assertTrue(root is ScrollView)
            assertNotEquals(activity.resources.getResourceName(it), View.NO_ID, root.id)
        }
    }
}
