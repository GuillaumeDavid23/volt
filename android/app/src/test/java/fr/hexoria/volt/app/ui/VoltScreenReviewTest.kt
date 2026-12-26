package fr.hexoria.volt.app.ui

import android.text.Spanned
import android.text.style.URLSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.organicmaps.R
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
import org.robolectric.annotation.Config

/** The defects seen on the emulator during the screen by screen review of Alpha 6.1 (candidate c155733c). */
@RunWith(RobolectricTestRunner::class)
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
