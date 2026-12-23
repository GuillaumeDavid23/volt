package fr.hexoria.volt.app

import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A planned charging stop: what the charging screen opens with, and the level the trip goes on with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeStopTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
    }

    @After
    fun tearDown() {
        VoltAutoStops.clear()
        VoltLevelQuestions.reset(app)
        clean()
        VoltVehicle.use(null)
    }

    private fun mark(title: String) =
        RouteMarkData(title, null, RouteMarkType.Intermediate, 0, true, false, true, 48.0, 2.0)

    @Test
    fun theScreenOpensWithThePlannedStopWhateverItsTitle() {
        val station = ChargingStation("S1", "Station", 48.0, 2.0, 120.0, setOf(Connector.CCS), source = "test")
        val stop = ChargeStop(StationOnRoute(station, 50.0, 0.0), 9.0, 38.0, 900.0)
        VoltAutoStops.put(48.0, 2.0, VoltAutoStops.Entry("S1", stop, 0))

        val intent = VoltChargeOffer.screen(app, mark("Another title"))

        assertEquals(120.0, intent.getDoubleExtra(VoltChargeActivity.EXTRA_KW, 0.0), 0.0)
        assertEquals(38.0, intent.getDoubleExtra(VoltChargeActivity.EXTRA_TARGET, 0.0), 0.0)
    }

    @Test
    fun awayFromAPlannedStopNothingIsPrefilled() {
        val intent = VoltChargeOffer.screen(app, null)
        assertFalse(intent.hasExtra(VoltChargeActivity.EXTRA_KW))
        assertFalse(intent.hasExtra(VoltChargeActivity.EXTRA_TARGET))
    }

    @Test
    fun theOfferStaysAsLongAsTheCarIsAtTheStop() {
        val panel = LayoutInflater.from(ContextThemeWrapper(app, R.style.MwmTheme))
            .inflate(R.layout.layout_nav_bottom, null)
        val row = panel.findViewById<View>(R.id.volt_nav_charge_prompt)
        val text = panel.findViewById<TextView>(R.id.volt_nav_charge_text)
        VoltChargeOffer.bind(panel, null)
        assertEquals("hidden on the road", View.GONE, row.visibility)

        repeat(3) { VoltChargeOffer.bind(panel, mark("⚡ Station")) }
        assertEquals(View.VISIBLE, row.visibility)
        assertTrue("${text.text}", text.text.startsWith("Charging at"))

        val session =
            ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, ChargeStart(9.0, 2.0, MIN), 38.0)
        VoltChargeStore.start(app, session)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("the way back to a charge under way", View.VISIBLE, row.visibility)
        assertEquals(app.getString(R.string.volt_prep_charging), text.text.toString())

        VoltChargeStore.end(app, null)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("cancelled: can be followed again", View.VISIBLE, row.visibility)

        VoltChargeStore.start(app, session)
        VoltChargeStore.end(app, session.finish(2 * MIN, 38.0).stop)
        VoltChargeOffer.bind(panel, mark("⚡ Station"))
        assertEquals("charged: nothing more to offer", View.GONE, row.visibility)

        VoltChargeOffer.bind(panel, null)
        VoltChargeOffer.bind(panel, mark("⚡ Next station"))
        assertEquals("the next stop has its own", View.VISIBLE, row.visibility)
    }

    @Test
    fun drivingOnWithTheChargeOpenKeepsTheEstimateAndAsks() {
        VoltVehicle.use(null, VehicleProfile.PEUGEOT_E208_2020)
        val now = System.currentTimeMillis()
        VoltSetup.manual.restore(9.0, now - 16 * MIN)
        val start = ChargeStart(9.0, 2.0, now - 15 * MIN)
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 120.0, start, 38.0)
        VoltChargeStore.start(app, session)
        val expected = session.progressAt(now).socPercent

        VoltLevelQuestions.leaveCharger(app, session, now)

        assertNull("the charge is over", VoltChargeStore.active(app))
        assertEquals(1, VoltChargeStore.stops(app).size)
        assertNull("the level before the charge is gone", VoltSetup.manual.lastBattery)
        val level = VoltSetup.estimate.lastBattery!!
        assertEquals(DataOrigin.ESTIMATED, level.origin)
        assertEquals(expected, level.socPercent, 0.5)
        val question = DriverQuestions.board.current
        assertTrue("$question", question is DriverQuestion.ConfirmLevel)
    }

    private companion object {
        const val MIN = 60_000L
    }
}
