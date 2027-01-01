package fr.hexoria.volt.app

import android.content.Context
import fr.hexoria.volt.app.ui.VoltChargerHoursText
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.refuel.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What is said of a charger's hours, and the places where the driver said the car charges. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltChargerHoursTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private fun stop(hours: String?, at: LocalTime?) = ChargeStop(
        StationOnRoute(
            ChargingStation("a", "a", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test", hours = hours),
            10.0,
            0.0,
        ),
        20.0,
        60.0,
        20 * 60.0,
        arrivalAt = at,
    )

    @Test
    fun aStopSaysItsHoursOnlyWhenItHasSome() {
        val night = LocalTime(1, 22 * 60)
        val noon = LocalTime(1, 12 * 60)
        val sunday = LocalTime(7, 12 * 60)
        assertEquals(
            "Fermée à votre passage d’après ses horaires déclarés (08:00-19:00)",
            VoltChargerHoursText.atStop(ctx, stop(SHOP, night)),
        )
        assertEquals("Horaires déclarés : 08:00-19:00", VoltChargerHoursText.atStop(ctx, stop(SHOP, noon)))
        assertEquals(
            "Fermée ce jour-là d’après ses horaires déclarés",
            VoltChargerHoursText.atStop(ctx, stop(SHOP, sunday)),
        )
        assertNull(VoltChargerHoursText.atStop(ctx, stop("24/7", night)))
        assertNull(VoltChargerHoursText.atStop(ctx, stop(null, night)))
        assertNull(VoltChargerHoursText.atStop(ctx, stop(SHOP, null)))
    }

    @Test
    fun theCardNeverCallsUnknownHoursOpen() {
        val monday = LocalTime(1, 600)
        assertEquals("Déclarée ouverte 24 h/24", VoltChargerHoursText.today(ctx, "24/7", monday))
        assertEquals("Horaires déclarés : 08:00-19:00", VoltChargerHoursText.today(ctx, SHOP, monday))
        assertEquals("Déclarée fermée aujourd’hui", VoltChargerHoursText.today(ctx, SHOP, LocalTime(7, 600)))
        assertEquals("Horaires inconnus", VoltChargerHoursText.today(ctx, null, monday))
        assertEquals("Horaires inconnus", VoltChargerHoursText.today(ctx, "selon magasin", monday))
    }

    @Test
    fun aDestinationWhereTheCarChargesIsKnownAgain() {
        ctx.getSharedPreferences("volt_places", Context.MODE_PRIVATE).edit()
            .putString("stays", "48.0000,2.0000|YES;7.4;120;true|1\n49.0000,2.0000|NO;;;true|1\nbroken|YES;;;true|1")
            .commit()
        fun said(lat: Double) = VoltDestinationCharge.saidToCharge(ctx) { a, b -> a == lat && b == 2.0 }
        assertTrue(said(48.0))
        assertFalse(said(49.0))
        assertFalse(said(50.0))
    }

    private companion object {
        const val SHOP = "Mo-Sa 08:00-19:00"
    }
}
