package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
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
 * Alpha 4.5 floating map controls and map attribution over a flat map-coloured background (the map itself
 * needs the engine). Skipped unless VOLT_SCREENSHOTS_DIR is set (see [VoltScreenshots]).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltA45FinCartoScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun widths() {
        for (w in listOf(320, 360, 390, 412, 480)) {
            RuntimeEnvironment.setQualifiers("fr-rFR-w${w}dp-h${w * 2}dp-xxhdpi")
            render("c-w$w-day", DAY)
            RuntimeEnvironment.setQualifiers("fr-rFR-w${w}dp-h${w * 2}dp-night-xxhdpi")
            render("c-w$w-night", NIGHT)
        }
    }

    @Test
    fun landscapeAndFonts() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w780dp-h360dp-land-xxhdpi")
        render("c-land-day", DAY)
        RuntimeEnvironment.setQualifiers("fr-rFR-w320dp-h640dp-xxhdpi")
        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        render("c-w320-font200-day", DAY)
        RuntimeEnvironment.setQualifiers("fr-rFR-w320dp-h640dp-night-xxhdpi")
        render("c-w320-font200-night", NIGHT)
    }

    private fun render(name: String, mapColor: Int) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val activity = newActivity()
        val view = LayoutInflater.from(activity).inflate(R.layout.map_buttons_layout_regular, null)
        view.setBackgroundColor(mapColor)
        val bitmap = VoltScreenshots.screen(activity, view, keepBackground = true)
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private companion object {
        const val LARGE_FONT_SCALE = 2.0f
        val DAY = Color.rgb(0xEE, 0xF1, 0xF6)
        val NIGHT = Color.rgb(0x14, 0x20, 0x33)
    }
}
