package fr.hexoria.volt.app.voice.natural

import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.hexoria.volt.ev.voice.natural.NaturalText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the VoltNav Natural text preparation on the device: Android's ICU regex rejects patterns that the JVM of
 * the unit tests accepts (the `(?U)` flag stopped the voice from loading on every phone).
 */
@RunWith(AndroidJUnit4::class)
class NaturalTextOnAndroidTest {
    @Test
    fun preparesTextWithAndroidRegex() {
        val prepared = NaturalText(emptyMap(), removeSemicolons = false)
            .prepare("dans 300 mètres,\t tournez à droite !")
        assertEquals("Dans 300 mètres, tournez à droite !", prepared.text)
    }
}
