package fr.hexoria.volt.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The car cuts an alert after two short lines: what matters comes first, and the phone keeps its longer words. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltCarAskTextTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun question(need: ChargeNeed, nearFastRoad: Boolean = false, stop: Boolean = true): DriverQuestion {
        val station = ChargingStation(
            "S1",
            "A charger whose name takes more than a whole line of the car",
            48.0,
            2.0,
            120.0,
            setOf(Connector.CCS),
            source = "test",
        )
        val onRoute = StationOnRoute(station, 12.0, 0.5, nearFastRoad = nearFastRoad)
        val stops = listOf(ChargeStop(onRoute, 9.0, 38.0, 900.0))
        return DriverQuestion.AddCharge(
            ChargeProposal(need, 4.0, false, if (stop) stops else emptyList(), 33.0, 120.0),
        )
    }

    private fun detail(question: DriverQuestion) =
        VoltQuestionText.carDetail(context, question)!!.replace('\u00a0', ' ').replace('\u202f', ' ')

    @Test
    fun theTitleHoldsOnOneLine() {
        assertEquals("Recharge nécessaire", VoltQuestionText.carTitle(context, question(ChargeNeed.BREAKDOWN)))
        assertEquals("Recharge conseillée", VoltQuestionText.carTitle(context, question(ChargeNeed.COMFORT)))
    }

    @Test
    fun theDistanceAndTheDoubtsComeBeforeTheName() {
        assertTrue(detail(question(ChargeNeed.COMFORT)).startsWith("Dans 12 km · "))
        val lines = detail(question(ChargeNeed.COMFORT, nearFastRoad = true)).lines()
        assertEquals(2, lines.size)
        assertEquals(context.getString(R.string.volt_trip_access_to_confirm), lines[0])
    }

    @Test
    fun aRiskWithoutAnyChargerIsSaid() {
        assertEquals(
            context.getString(R.string.volt_car_ask_no_station),
            detail(question(ChargeNeed.BREAKDOWN, stop = false)),
        )
    }
}
