package fr.hexoria.volt.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.PrepState
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** Emulator: a charger just accepted was replaced without a word, its check counting a cold cabin. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltAcceptedStopsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val a = station("a", "Borne du Parc")
    private val b = station("b", "Borne du Port")

    private fun station(id: String, name: String) =
        ChargingStation(id, name, 47.0, 5.0, 150.0, setOf(Connector.CCS), source = "t")

    private fun ready(vararg stations: ChargingStation) = PrepState.Ready(
        1,
        ChargePlan(true, stations.map { ChargeStop(StationOnRoute(it, 50.0, 0.0), 14.0, 30.0, 600.0) }, 15.0, 1.0, 1.0),
        null,
    )

    private fun warmsTheCabin() = VoltAcceptedStops.estimator().environment.cabinCold

    @Before
    @After
    fun clean() {
        VoltAcceptedStops.forget()
        VoltVehicle.setNavigating(false)
    }

    @Test
    fun aCarJustDrivenOrChargedIsNotWarmedAgain() {
        VoltVehicle.setNavigating(true)
        VoltVehicle.setNavigating(false) // the stops change: the guidance waits for the new route
        VoltAcceptedStops.accept(listOf(a))
        assertFalse(warmsTheCabin())
    }

    @Test
    fun aTripLeavingFromAParkedCarCountsTheWarmUp() = assertTrue(warmsTheCabin())

    @Test
    fun aPreviewLeftOpenCountsTheWarmUpAgain() {
        VoltAcceptedStops.accept(listOf(a))
        ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        assertTrue(warmsTheCabin())
    }

    @Test
    fun anotherTripAfterThisOneCountsTheWarmUp() {
        VoltAcceptedStops.accept(listOf(a))
        VoltTripPrep.forgetTrip()
        assertTrue(warmsTheCabin())
    }

    @Test
    fun aChargerReplacedIsToldWithItsReason() {
        VoltAcceptedStops.accept(listOf(a))
        VoltAcceptedStops.refused(tooLow = true)
        VoltAcceptedStops.refused(tooLow = false) // about the plan made next
        VoltAcceptedStops.judge(PrepState.Planning(1, true))
        assertNull(VoltAcceptedStops.text(context))
        VoltAcceptedStops.judge(ready(b))
        assertEquals(
            "Borne du Port remplace Borne du Parc : une fois le trajet calculé, il serait resté trop peu de batterie " +
                "en arrivant à la borne acceptée.",
            VoltAcceptedStops.text(context),
        )
        assertEquals("⚠ Borne du Port remplace Borne du Parc, batterie trop juste", VoltAcceptedStops.inCar(context))
        // The driver then takes another one: their choice, nothing to tell.
        VoltAcceptedStops.judge(ready(station("c", "C")))
        assertNull(VoltAcceptedStops.text(context))
    }

    @Test
    fun aChargerWithoutAWayThereSaysSo() {
        VoltAcceptedStops.accept(listOf(a))
        VoltAcceptedStops.refused(tooLow = false)
        VoltAcceptedStops.judge(ready(b))
        assertEquals("⚠ Borne du Port remplace Borne du Parc, sans accès convenable", VoltAcceptedStops.inCar(context))
    }

    @Test
    fun theChargerAcceptedAndKeptSaysNothing() {
        VoltAcceptedStops.accept(listOf(a))
        VoltAcceptedStops.judge(ready(a))
        assertNull(VoltAcceptedStops.text(context))
        assertNull(VoltAcceptedStops.inCar(context))
    }
}
