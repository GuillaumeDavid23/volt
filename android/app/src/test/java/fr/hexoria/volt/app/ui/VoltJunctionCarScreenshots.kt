package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.os.Looper
import app.organicmaps.car.junction.VoltJunctionArt
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.nav.junction.JunctionScenario
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The still image of a junction that Android Auto shows in its guidance card, saved in junctions/ as car-*.png. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltJunctionCarScreenshots {
    private fun image(id: String, night: Boolean): Bitmap {
        val file = File("../libs/ev/src/test/resources/junctions/$id.json")
        val scene = requireNotNull(JunctionSceneBuilder.build(JunctionScenario.parse(file.readText()).data))
        var image: Bitmap? = null
        VoltJunctionArt.still(RuntimeEnvironment.getApplication(), night, scene, 500, 312) { image = it }
        val end = System.nanoTime() + 5_000_000_000
        while (image == null && System.nanoTime() < end) {
            Thread.sleep(50)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertNotNull(image)
        val dir = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "junctions") }
        if (dir != null) {
            dir.mkdirs()
            File(dir, "car-$id-${if (night) "nuit" else "jour"}.png").outputStream().use {
                requireNotNull(image).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        return requireNotNull(image)
    }

    @Test
    fun theCardOfTheCarHasAStillImageByDayAndByNight() {
        for (id in listOf("sortie-2-voies-sur-3", "bifurcation-gauche-2-voies-sur-4")) {
            val day = image(id, false)
            val night = image(id, true)
            assertEquals(500, day.width)
            assertNotEquals(day.getPixel(300, 5), night.getPixel(300, 5))
        }
    }
}
