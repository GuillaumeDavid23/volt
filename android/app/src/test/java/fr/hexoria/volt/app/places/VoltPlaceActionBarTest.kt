package fr.hexoria.volt.app.places

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.ui.VoltAdaptiveRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The action bar of the place card never cuts a word, with the real text widths. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltPlaceActionBarTest {
    /** The bar of a saved track, the fullest one, or of a place, at [width] dp. */
    private fun bar(width: Int, font: Float, track: Boolean): LinearLayout {
        RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h800dp-xxhdpi")
        RuntimeEnvironment.setFontScale(font)
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
        val bar = LayoutInflater.from(a).inflate(R.layout.pp_buttons_fragment, null)
        val container = bar.findViewById<LinearLayout>(R.id.container)
        fun add(icon: Int, title: Int) =
            container.addView(VoltPlaceActionBar.secondary(container, icon, a.getString(title), false))
        add(R.drawable.ic_route_from, R.string.p2p_from_here)
        if (track) add(R.drawable.ic_route_via, R.string.placepage_add_stop)
        add(R.drawable.ic_bookmarks_off, R.string.save)
        if (track) add(R.drawable.ic_more, R.string.placepage_more_button)
        val main = if (track) R.string.navigate_track else R.string.volt_place_route_short
        container.addView(VoltPlaceActionBar.primary(container, R.drawable.ic_route_to, a.getString(main)))
        VoltPlaceActionBar.arrange(container)
        val px = (width * a.resources.displayMetrics.density).toInt()
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return container
    }

    @Test
    fun noWordIsCutOnAnyScreen() {
        for (width in listOf(320, 360, 384, 412, 480)) {
            for (font in listOf(1f, 1.15f, 1.3f, 2f)) {
                for (track in listOf(true, false)) {
                    val bar = bar(width, font, track)
                    assertFalse("$width dp, $font, track=$track", VoltAdaptiveRow.breaksWord(bar))
                }
            }
        }
    }

    @Test
    fun aFullBarPutsItsMainActionOnItsOwnRowAndKeepsTheLabels() {
        val bar = bar(384, 1f, track = true)
        assertEquals(LinearLayout.VERTICAL, bar.orientation)
        assertEquals(R.id.volt_place_cta, bar.getChildAt(0).id)
        assertTrue(bar.findViewById<View>(R.id.title).isVisible)
    }

    @Test
    fun aPlaceKeepsOneRow() {
        assertEquals(LinearLayout.HORIZONTAL, bar(412, 1f, track = false).orientation)
    }
}
