package fr.hexoria.volt.app.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.smart.VoltSmartStrip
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
 * Route preparation sheet (Alpha 4 UI review) on small and large phones, landscape, tablet and 130 % font, light and
 * dark. Skipped unless VOLT_SCREENSHOTS_DIR is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
class VoltPrepScreenshots {
    /** The scenes whose name starts so; all of them by default. */
    private val only = System.getenv("VOLT_SCREENSHOTS_ONLY").orEmpty()
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun large() = render("large-light")

    @Test
    fun largeDark() {
        RuntimeEnvironment.setQualifiers("+night")
        render("large-dark")
    }

    @Test
    fun small() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w360dp-h640dp-xhdpi")
        render("small-light")
    }

    @Test
    fun smallDark() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w360dp-h640dp-night-xhdpi")
        render("small-dark")
    }

    @Test
    fun landscape() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w915dp-h412dp-land-xxhdpi")
        render("land-light")
    }

    @Test
    fun tablet() {
        RuntimeEnvironment.setQualifiers("fr-rFR-sw600dp-w600dp-h960dp-xhdpi")
        render("tablet-light")
    }

    @Test
    fun smallLargeFont() {
        RuntimeEnvironment.setQualifiers("fr-rFR-w360dp-h640dp-xhdpi")
        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        render("small-font130")
    }

    private fun render(variant: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        VoltSmartStrip.toMap = {}
        (VoltPrepScenes.scenes() + VoltSmartScenes.scenes()).filter {
            it.first.startsWith(only)
        }.forEach { (name, scene) ->
            val bitmap = scene(newActivity())
            File(dir, "$name-$variant.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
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
