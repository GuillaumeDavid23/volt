package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.app.VoltObdFragment
import fr.hexoria.volt.app.VoltVehicleFragment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alpha 4.5 garage, settings, about and vehicle screens, day and night, French and 130 % fonts.
 * Skipped unless VOLT_SCREENSHOTS_DIR is set (see [VoltScreenshots]). The vehicles are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltA45GarageScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun day() = renderAll("a45-day")

    @Test
    fun night() {
        RuntimeEnvironment.setQualifiers("+fr-rFR-night")
        renderAll("a45-night-fr")
    }

    @Test
    fun frenchLargeFont() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w360dp-h740dp-xxhdpi")
        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        renderAll("a45-fr-font130")
    }

    private fun renderAll(suffix: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val app = RuntimeEnvironment.getApplication()
        VoltGarage.resetForTests()
        VoltGarage.update(app) {
            it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
                .put(GarageEntries.manualElectric("other", "Test EV", 48.0, null, null))
        }
        scenes().forEach { (name, scene) ->
            val bitmap = scene(newActivity())
            File(dir, "$name-$suffix.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        VoltGarage.resetForTests()
    }

    internal fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "g1-garage" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_garage_title, VoltGarageFragment()) },
        "g2-settings" to ::settingsHub,
        "g6-maps" to ::nearbyMaps,
        "g3-about" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_cat_about, VoltAboutFragment()) },
        "g4-vehicle" to { a ->
            VoltScreenshots.fragmentScreen(a, R.string.volt_vehicle_title, VoltVehicleFragment())
        },
        "g5-obd" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_obd_title, VoltObdFragment()) },
    )

    /** The settings hub as SettingsPrefsFragment binds it (attribution footer, rows of debug builds). */
    class BoundPrefs : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.prefs_main, null)
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            view.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_window))
            VoltSettings.bind(
                this,
                object : VoltSettings.RoutingProfileSetting {
                    override fun get() = "fast"

                    override fun set(value: String) = Unit
                },
                FakeMapTheme(),
            )
            VoltSettingsCards.install(this)
            listView.scrollToPosition((listView.adapter?.itemCount ?: 1) - 1)
        }
    }

    private fun settingsHub(a: AppCompatActivity): Bitmap =
        VoltScreenshots.fragmentScreen(a, R.string.settings, BoundPrefs())

    /** Region rows as the nearby maps screen lays them out (the screen itself needs the map storage). */
    private fun nearbyMaps(a: AppCompatActivity): Bitmap {
        val root = LayoutInflater.from(a).inflate(R.layout.volt_screen_nearby_maps, null)
        val list = root.findViewById<LinearLayout>(R.id.volt_nearby_list)
        val rows = listOf(
            Triple(R.string.volt_garage_a45_maps_downloaded, "Region A", false),
            Triple(R.string.volt_garage_a45_maps_offered, "Region B", true),
        )
        for ((title, name, selectable) in rows) {
            val header = LayoutInflater.from(a).inflate(R.layout.volt_nearby_section_header, list, false) as TextView
            header.setText(title)
            list.addView(header)
            val row = LayoutInflater.from(a).inflate(R.layout.volt_nearby_map_row, list, false)
            row.findViewById<TextView>(R.id.volt_nearby_row_name).text = name
            row.findViewById<TextView>(R.id.volt_nearby_row_detail).text = "12 km · 42 MB"
            row.findViewById<View>(if (selectable) R.id.volt_nearby_row_check else R.id.volt_nearby_row_done)
                .visibility = View.VISIBLE
            list.addView(row)
        }
        return VoltScreenshots.withToolbar(a, R.string.volt_nearby_title, root)
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private companion object {
        const val LARGE_FONT_SCALE = 1.3f
    }
}
