package fr.hexoria.volt.app.smart

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltTripSamples
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.smart.DepartureOption
import fr.hexoria.volt.ev.smart.Headline
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.TripAdvisor
import fr.hexoria.volt.ev.smart.TripMoney
import fr.hexoria.volt.ev.smart.TripStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** « Partir plus tard » : only the hours that change something, and one line when none does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr", application = android.app.Application::class)
class VoltSmartDeparturesTest {
    private val shown = VoltTripSamples.option(0, true, 7200.0, 150.0, emptyList(), 30.0, 5.0, TollInfo.None)
        .let { RouteFigures(it, TripMoney(it.energyCost, RouteFigures.tollOf(it)), null) }
    private val at = System.currentTimeMillis() + 3_600_000L
    private var left: Long? = null

    private fun rows(vararg headlines: Headline): List<View> {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            .also { it.get().setTheme(R.style.MwmTheme) }.setup().get()
        val block = LayoutInflater.from(a).inflate(R.layout.volt_smart_details, null)
        val advice = TripAdvisor(TripStyle.SMART).advise(listOf(shown), shown.option.id, null)
        val departures = headlines.mapIndexed { i, h -> DepartureOption(at + i, shown, h) }
        val found = VoltSmartStudies.Found(shown, departures = departures)
        val input = VoltSmartDetails.Input(advice, shown, R.string.volt_smart_style_smart, found)
        VoltSmartDetails.bind(
            block,
            input,
            object : VoltSmartDetails.Actions {
                override fun leave(departMs: Long) {
                    left = departMs
                }
            },
        )
        val all = block.findViewById<ViewGroup>(R.id.volt_smart_sections).children.toList()
        val title = a.getString(R.string.volt_smart_departure_title)
        return all.dropWhile { (it as? TextView)?.text != title }.drop(1)
    }

    private fun text(row: View) = row.findViewById<TextView>(R.id.volt_smart_row_text).text.toString()

    @Test
    fun onlyTheHoursThatMatterAreShown() {
        val rows = rows(Headline.Equivalent, Headline.CostsMore(14, 2.1))
        assertEquals(2, rows.size)
        assertTrue(text(rows[0]), "14" in text(rows[0]))
        rows[0].performClick()
        assertEquals(at + 1, left)
        assertTrue(text(rows[1]), "trafic" in text(rows[1]))
    }

    @Test
    fun oneLineSaysThatWaitingChangesNothing() {
        val rows = rows(Headline.Equivalent, Headline.Equivalent)
        assertEquals(1, rows.size)
        assertTrue(text(rows[0]), "presque rien" in text(rows[0]))
        assertTrue(rows().isEmpty())
    }
}
