package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicator
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.obd.ObdLabFragment
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Alpha 4.5.1 global consistency pass: the screens changed since the consolidation (privacy, main menu, strict reserve
 * in the charge choice, Hesdin top-up choice) and the OBD2, garage and settings screens, at 320 and 412 dp, font ×1.0
 * and ×2.0, day and night, plus 800 dp at ×1.5, in French. Real app views fed with test fixtures (vehicle, levels),
 * not mock-ups. Skipped unless VOLT_SCREENSHOTS_DIR is set; VOLT_SWEEP_ONLY narrows the scenes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA451CoherenceScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "coherence") }
    private val only: Set<String>? = System.getenv("VOLT_SWEEP_ONLY")?.split(',')?.map { it.trim() }?.toSet()

    @After
    fun tearDown() {
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        ShadowDialog.getLatestDialog()?.dismiss()
    }

    @Test
    fun day() = captures("notnight", GRID + WIDE)

    @Test
    fun night() = captures("night", GRID)

    private fun captures(theme: String, sizes: List<Triple<Int, Int, Float>>) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        for ((name, scene) in scenes().filter { only == null || it.first in only }) {
            for ((width, height, font) in sizes) {
                RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${height}dp-port-$theme-xhdpi")
                RuntimeEnvironment.setFontScale(font)
                fixtures()
                val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
                controller.get().setTheme(R.style.MwmTheme)
                val activity = controller.setup().get()
                val bitmap = scene(activity)
                File(dir, "$name-$width-f${(font * 10).toInt()}-$theme.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
                ShadowDialog.getLatestDialog()?.dismiss()
                controller.pause().stop().destroy()
            }
        }
    }

    private fun fixtures() {
        VoltVehicle.use(ManualVehicleDataProvider().apply { restore(82.0, System.currentTimeMillis() - 15 * MIN_MS) })
        VoltGarage.resetForTests()
        VoltGarage.update(RuntimeEnvironment.getApplication()) {
            it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
        }
    }

    private fun vehicle(): GarageVehicle = VoltGarage.get(RuntimeEnvironment.getApplication()).vehicles.first()

    private fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> {
        val dialogs = VoltA45Fin2DialogsScreenshots()
        val garage = VoltA45GarageScreenshots().scenes().toMap()
        val legacy = (VoltScreenshotScenes.scenes() + VoltAlpha4Scenes.scenes() + VoltPrepScenes.scenes()).toMap()
        return listOf(
            "c01-confidentialite" to legacy.getValue("12-settings-privacy"),
            "c02-menu-plus" to dialogs::menuGrid,
            "c03-reserve-stricte" to { a ->
                VoltChargeChoiceDialog.show(a, vehicle())
                dialogs.centered(a, ShadowDialog.getLatestDialog())
            },
            "c04-choix-recharge-hesdin" to legacy.getValue("74-prep-hesdin-topup"),
            "c05-vehicule" to garage.getValue("g4-vehicle"),
            "c06-tableau-obd" to legacy.getValue("50-a4-dashboard-checked"),
            "c07-obd" to garage.getValue("g5-obd"),
            "c08-obd-assistant" to legacy.getValue("52-a4-setup"),
            "c09-obd-labo" to { a ->
                VoltScreenshots.fragmentScreen(a, R.string.volt_obd_lab_title, ObdLabFragment())
            },
            "c10-reglages" to garage.getValue("g2-settings"),
            "c11-apropos" to garage.getValue("g3-about"),
            "c12-etats-boutons" to ::buttonStates,
        )
    }

    /**
     * The app's button styles (theme defaults and the tonal lab button), each enabled then disabled, and the loading
     * indicator: a sheet of the real styles, to check that a disabled button stays readable but no longer looks active.
     */
    private fun buttonStates(a: AppCompatActivity): Bitmap {
        val column = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.volt_space_l)
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(a.getColor(R.color.volt_surface))
        }
        val styles = listOf<(Boolean) -> MaterialButton>(
            { MaterialButton(a, null, com.google.android.material.R.attr.materialButtonStyle) },
            { LayoutInflater.from(a).inflate(R.layout.volt_a451_lab_button, column, false) as MaterialButton },
            { MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) },
            { MaterialButton(a, null, androidx.appcompat.R.attr.borderlessButtonStyle) },
        )
        for (make in styles) {
            for (enabled in listOf(true, false)) {
                column.addView(
                    make(enabled).apply {
                        text = a.getString(if (enabled) R.string.volt_setup_connect else R.string.volt_setup_retry)
                        isEnabled = enabled
                    },
                )
            }
        }
        column.addView(CircularProgressIndicator(a).apply { progress = LOADING_SAMPLE })
        column.addView(TextView(a).apply { setText(R.string.volt_state_loading) })
        return VoltScreenshots.withToolbar(a, R.string.volt_menu_title, ScrollView(a).apply { addView(column) })
    }

    private companion object {
        const val MIN_MS = 60_000L
        const val LOADING_SAMPLE = 60
        val GRID = listOf(
            Triple(320, 640, 1.0f),
            Triple(320, 640, 2.0f),
            Triple(412, 915, 1.0f),
            Triple(412, 915, 2.0f),
        )
        val WIDE = listOf(Triple(800, 1280, 1.5f))
    }
}
