package fr.hexoria.volt.app

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.TimePicker
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.ui.VoltDepartureSheet
import fr.hexoria.volt.ev.trip.PlannedDeparture
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
    qualifiers = "fr-rFR",
)
class VoltDepartureTest {
    private val zone = ZoneId.systemDefault()
    private val controller = mock(RoutingController::class.java)
    private val engine = mutableListOf<Long>()
    private lateinit var routing: MockedStatic<RoutingController>
    private val activity by lazy {
        Robolectric.buildActivity(AppCompatActivity::class.java).also { it.get().setTheme(R.style.MwmTheme) }
            .setup().get()
    }

    @Before
    fun setUp() {
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<RoutingController> { RoutingController.get() }.thenReturn(controller)
        VoltDeparture.tellEngine = { engine += it }
        VoltDeparture.forget()
        engine.clear()
    }

    @After
    fun tearDown() {
        VoltDeparture.forget()
        routing.close()
    }

    private fun tomorrow(hour: Int = 8) = PlannedDeparture.at(System.currentTimeMillis(), 1, hour, 0, zone)

    @Test
    fun aChosenTimeBuildsTheTripAgainForIt() {
        val before = VoltRouteAvoids.routingKey()
        VoltDeparture.set(tomorrow())
        assertEquals(tomorrow(), VoltDeparture.atMs())
        assertEquals(listOf(tomorrow() / 1000), engine)
        assertNotEquals(before, VoltRouteAvoids.routingKey())
        VoltDeparture.set(tomorrow())
        verify(controller, times(1)).onRoutingOptionsChanged()
    }

    @Test
    fun onceTheTimeWentByTheTripLeavesNowAndStaysTheSameRequest() {
        VoltDeparture.set(System.currentTimeMillis() - 1)
        val key = VoltDeparture.key
        assertFalse(VoltDeparture.isPlanned)
        assertEquals(0.0, VoltDeparture.leadS(), 0.0)
        assertTrue(VoltDeparture.atMs() >= System.currentTimeMillis() - 1000)
        assertEquals(key, VoltDeparture.key)
    }

    @Test
    fun guidanceLeavesNowWithoutAnotherRequest() {
        VoltDeparture.set(System.currentTimeMillis() + 60_000)
        val key = VoltDeparture.key
        assertFalse("a minute early: the same trip", VoltDeparture.startsTooEarly(activity))
        VoltDeparture.onStarted()
        assertNull(VoltDeparture.plannedMs)
        assertEquals(0L, engine.last())
        assertEquals(key, VoltDeparture.key)
        VoltDeparture.forget()
        assertEquals("", VoltDeparture.key)
    }

    @Test
    fun startingLongBeforeWorksTheTripOutForNowFirst() {
        VoltDeparture.set(tomorrow())
        assertTrue(VoltDeparture.startsTooEarly(activity))
        assertFalse(VoltDeparture.isPlanned)
        verify(controller, times(2)).onRoutingOptionsChanged()
        assertFalse(VoltDeparture.startsTooEarly(activity))
    }

    @Test
    fun theFormGivesTheDayAndTheTime() {
        var chosen: Long? = 0L
        val form = VoltDepartureSheet.show(activity, null) { chosen = it }
        val days = form.findViewById<ChipGroup>(R.id.volt_departure_days)
        assertEquals("Demain", (days.getChildAt(1) as Chip).text.toString())
        days.check(days.getChildAt(1).id)
        form.findViewById<TimePicker>(R.id.volt_departure_time).run {
            hour = 7
            minute = 30
        }
        form.findViewById<View>(R.id.volt_departure_ok).performClick()
        assertEquals(PlannedDeparture.at(System.currentTimeMillis(), 1, 7, 30, zone), chosen)
    }

    @Test
    fun aTimeGoneByIsRefused() {
        // Shown at noon: the morning of the same day is over.
        val noon = PlannedDeparture.at(System.currentTimeMillis(), 0, 12, 0, zone)
        val form = VoltDepartureSheet.show(activity, null, noon) {}
        val ok = form.findViewById<View>(R.id.volt_departure_ok)
        assertTrue(ok.isEnabled)
        form.findViewById<TimePicker>(R.id.volt_departure_time).hour = 9
        assertFalse(ok.isEnabled)
        val said = form.findViewById<TextView>(R.id.volt_departure_text).text.toString()
        assertEquals(activity.getString(R.string.volt_departure_past), said)
    }

    @Test
    fun theLineSaysTheDayUnlessItIsToday() {
        val chip = TextView(activity).also { (activity.window.decorView as ViewGroup).addView(it) }
        VoltDepartureSheet.bindChip(chip, null)
        assertEquals("Départ maintenant", chip.text.toString())
        VoltDepartureSheet.bindChip(chip, tomorrow())
        assertTrue(chip.text.toString(), chip.text.startsWith("Départ demain à "))
        val today = PlannedDeparture.at(System.currentTimeMillis(), 0, 23, 59, zone)
        VoltDepartureSheet.bindChip(chip, today)
        assertFalse(chip.text.toString(), "à" in chip.text)
    }
}
