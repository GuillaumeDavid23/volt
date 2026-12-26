package fr.hexoria.volt.app

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltMapAttributionView
import fr.hexoria.volt.app.ui.VoltScreenshots
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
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

/** What surrounds the map: scale above the attribution, band behind the status bar, one battery question at a time. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltMapChromeTest {
    private fun activity() = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun map(): AppCompatActivity {
        val a = activity()
        val root = FrameLayout(a)
        root.addView(View(a).apply { id = R.id.map })
        root.addView(View(a).apply { id = R.id.volt_status_scrim }, FrameLayout.LayoutParams(-1, 0))
        root.addView(LayoutInflater.from(a).inflate(R.layout.map_buttons_layout_regular, root, false))
        a.setContentView(root)
        VoltScreenshots.capture(a.window.decorView)
        return a
    }

    private fun assertScaleAboveCredit(a: AppCompatActivity) {
        val credit = a.findViewById<TextView>(R.id.volt_map_attribution)
        val map = VoltMapArea.box(a.findViewById(R.id.map))
        val pill = VoltMapArea.pill(credit)
        val textTop = VoltMapArea.box(credit).top + (credit.height - credit.layout.height) / 2
        assertTrue("$pill holds the text", pill.top <= textTop && pill.height() >= credit.layout.height)
        val margin = a.resources.getDimensionPixelSize(app.organicmaps.sdk.R.dimen.margin_ruler)
        val scaleBottom = map.bottom - margin - VoltMapArea.rulerOffset(a, 0)
        assertTrue("$scaleBottom $pill", scaleBottom <= pill.top)
        assertEquals("one line", 1, credit.lineCount)
    }

    @Test
    fun theScaleIsAboveTheAttribution() = assertScaleAboveCredit(map())

    @Test
    fun theMapLeavesTheAttributionAndTheButtonsFree() {
        val a = map()
        val decor = a.window.decorView
        val map = VoltMapArea.box(a.findViewById(R.id.map))
        val credit = a.findViewById<View>(R.id.volt_map_attribution)
        val position = a.findViewById<View>(R.id.my_position)
        val covers = VoltMapCovers.of(decor)
        for (view in listOf(VoltMapArea.pill(credit), VoltMapArea.box(position))) {
            assertTrue("$view in $covers", covers.contains(view.apply { offset(-map.left, -map.top) }))
        }
        position.isVisible = false
        assertEquals(covers.size - 1, VoltMapCovers.of(decor).size)
    }

    @Test
    fun theAttributionStaysWholeAboveASheet() {
        val a = map()
        val credit = a.findViewById<VoltMapAttributionView>(R.id.volt_map_attribution)
        val place = VoltMapArea.box(credit)
        val root = credit.rootView as ViewGroup
        fun sheet(top: Int) = View(a).apply {
            root.addView(this)
            layout(0, top, root.width, root.height)
        }
        // It would cut the text in the middle.
        val cutting = sheet(place.centerY())
        credit.keepAbove(cutting)
        assertEquals(place.centerY(), VoltMapArea.box(credit).bottom)
        credit.keepAbove(cutting)
        assertEquals("asked again", place.centerY(), VoltMapArea.box(credit).bottom)
        credit.keepAbove(sheet(place.bottom + 1))
        assertEquals(place, VoltMapArea.box(credit))
        credit.keepAbove(cutting)
        credit.keepAbove(null)
        assertEquals(place, VoltMapArea.box(credit))
    }

    @Test
    fun alsoInLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        assertScaleAboveCredit(map())
    }

    @Test
    fun aHigherPanelKeepsItsOffset() {
        val a = map()
        val high = a.findViewById<View>(R.id.map).height
        assertEquals(high, VoltMapArea.rulerOffset(a, high))
        a.findViewById<View>(R.id.volt_map_attribution).isVisible = false
        assertEquals(7, VoltMapArea.rulerOffset(a, 7))
    }

    @Test
    fun theBandFollowsTheStatusBar() {
        val a = map()
        val band = a.findViewById<View>(R.id.volt_status_scrim)
        VoltMapArea.statusScrim(a, 80)
        assertEquals(100, band.layoutParams.height)
        VoltMapArea.statusScrim(a, 0)
        assertEquals(0, band.layoutParams.height)
    }

    @Test
    fun theBatteryLevelIsAskedOnce() {
        val a = activity()
        val root = a.layoutInflater.inflate(R.layout.volt_trip_compact, FrameLayout(a), false)
        val form = root.findViewById<View>(R.id.volt_trip_ask_slot)
        val board = DriverQuestions.board
        VoltQuestionCard.install(a, root)
        assertTrue(form.isVisible)
        val question = DriverQuestion.ConfirmLevel(12)
        board.ask(question) {}
        assertTrue(root.findViewById<View>(R.id.volt_nav_question).isVisible)
        assertFalse(form.isVisible)
        board.withdraw(question.id)
        assertTrue(form.isVisible)
    }
}
