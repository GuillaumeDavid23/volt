package fr.hexoria.volt.app.ui

import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The next charger of the guidance panel: its whole name, also with large fonts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltNavTrioRowTest {
    private fun wholeName() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
            get().setTheme(R.style.MwmTheme)
            setup()
        }.get()
        VoltNavScenes.nav(a) { VoltNavScenes.fillRoyan(it, VoltNavScenes.LONG_NAME) }
        val label = a.findViewById<TextView>(R.id.volt_nav_cell_next_label)
        assertEquals(VoltNavScenes.LONG_NAME, label.text.toString())
        val cut = (0 until label.layout.lineCount).sumOf { label.layout.getEllipsisCount(it) }
        assertEquals(label.text.toString(), 0, cut)
        assertEquals(label.text.length, label.layout.getLineEnd(label.layout.lineCount - 1))
    }

    @Test
    @Config(qualifiers = "fr-rFR-w411dp-h914dp-xhdpi")
    fun aLongChargerNameIsWhole() = wholeName()

    @Test
    @Config(qualifiers = "fr-rFR-w360dp-h740dp-xhdpi", fontScale = 1.3f)
    fun aLongChargerNameIsWholeWithLargeFonts() = wholeName()
}
