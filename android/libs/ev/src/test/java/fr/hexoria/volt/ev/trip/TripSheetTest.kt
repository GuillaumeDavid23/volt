package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSheetTest {
    @Suppress("LongParameterList")
    private fun stop(
        id: String,
        name: String,
        arrive: Double,
        leave: Double,
        chargeS: Double,
        driver: Boolean = false,
    ) = TripStop(
        ChargeStop(
            StationOnRoute(
                ChargingStation(id, name, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
                1.0,
                0.0,
            ),
            arrive,
            leave,
            chargeS,
        ),
        0.0,
        driver,
    )

    @Suppress("LongParameterList")
    private fun option(
        variant: Int,
        active: Boolean,
        driveS: Double,
        stops: List<TripStop>,
        eur: Double?,
        toll: TollInfo,
        checked: Boolean = active,
        gen: Int = 1,
    ) = TripOption(
        TripOptionId(gen, variant),
        active,
        driveS,
        600.0,
        stops,
        15.0,
        true,
        eur?.let { Money.of(it, Provenance.ESTIMATED) } ?: Money.unknown("price"),
        toll,
        checked,
    )

    private val royan = listOf(
        stop("a", "IONITY AIRE DE POITIERS SUD", 14.0, 72.0, 45 * 60.0),
        stop("b", "Fastned Niort", 12.0, 75.0, 52 * 60.0),
        stop("c", "TOTALENERGIES SAINTES", 15.0, 60.0, 40 * 60.0),
    )

    @Test
    fun theSheetReadsTheShownOption() {
        val board = TripOptions().apply { reset(1) }
        val shown = option(0, true, 7 * 3600.0 + 25 * 60.0, royan, 38.4, TollInfo.Tolled(412.0))
        board.settle(shown)
        val sheet = TripSheet.of(board, 62.0, emptyList())!!
        assertEquals(shown, sheet.shown)
        assertEquals(9 * 3600.0 + 42 * 60.0, sheet.shown.totalS, 0.0)
        assertTrue(sheet.routes.isEmpty())
    }

    @Test
    fun noSheetWithoutAShownRoute() {
        assertNull(TripSheet.of(TripOptions().apply { reset(1) }, 62.0, emptyList()))
    }

    @Test
    fun timelineKeepsDriverStopsInRouteOrderAndReadableNames() {
        val shown = option(0, true, 1000.0, royan, 38.4, TollInfo.None)
        val points = listOf(
            TripSheet.RoutePoint("IONITY", "a"),
            TripSheet.RoutePoint("Chez Paul", null),
            TripSheet.RoutePoint("x", "b"),
        )
        val steps = TripSheet.steps(shown, 62.0, points)
        assertEquals(TripSheet.Step.Departure(62.0), steps.first())
        assertEquals("Ionity Aire de Poitiers Sud", (steps[1] as TripSheet.Step.Charge).name)
        assertEquals(TripSheet.Step.DriverStop("Chez Paul"), steps[2])
        assertEquals("Fastned Niort", (steps[3] as TripSheet.Step.Charge).name)
        // Not on the route yet: after the others.
        assertEquals("TotalEnergies Saintes", (steps[4] as TripSheet.Step.Charge).name)
        assertEquals(TripSheet.Step.Arrival(15.0), steps.last())
        assertEquals(6, steps.size)
    }

    @Test
    fun aDriverChargerWithoutUsefulChargeIsSaid() {
        val useless = stop("d", "Borne", 29.0, 29.0, 60.0, driver = true)
        val shown = option(0, true, 1000.0, listOf(useless), 2.0, TollInfo.None)
        val charge = TripSheet.steps(shown, 50.0, emptyList())[1] as TripSheet.Step.Charge
        assertEquals(false, charge.useful)
    }

    @Test
    fun cardsCarryOneTagAndTheirTradeOff() {
        val shown = option(0, true, 7 * 3600.0, royan, 38.4, TollInfo.Tolled(412.0))
        val noToll = option(1, false, 7 * 3600.0 + 20 * 60.0, royan + royan.take(1), 35.2, TollInfo.None)
        val longer = option(2, false, 8 * 3600.0, royan, 39.0, TollInfo.Unknown)
        val cards = TripSheet.cards(shown, listOf(longer, shown, noToll))
        assertEquals(listOf(0, 1, 2), cards.map { it.option.variant })
        assertEquals(TripSheet.Tag.FASTEST, cards[0].tag)
        assertEquals(TripSheet.Tag.NO_TOLL, cards[1].tag)
        assertNull(cards[2].tag)
        assertNull(cards[0].vsShown)
        // The no-toll route against the shown one: slower by the charge it adds and its driving, cheaper.
        val vs = cards[1].vsShown!!
        assertEquals(-(20 + 45), vs.minutesSaved)
        assertEquals(1, vs.extraStops)
        assertEquals(-3.2, vs.energyEurMore!!, 0.001)
        assertEquals(TripComparison.TollChange.AVOIDS_TOLL, vs.toll)
    }

    @Test
    fun noTradeOffBeforeTheShownRouteIsChecked() {
        val shown = option(0, true, 7 * 3600.0, royan, 38.4, TollInfo.None, checked = false)
        val other = option(1, false, 8 * 3600.0, royan, 30.0, TollInfo.None)
        assertTrue(TripSheet.cards(shown, listOf(shown, other)).all { it.vsShown == null })
    }

    @Test
    fun tiesGetNoTag() {
        val a = option(0, true, 3600.0, emptyList(), null, TollInfo.None)
        val b = option(1, false, 3600.0 + 60.0, emptyList(), null, TollInfo.None)
        assertTrue(TripSheet.cards(a, listOf(a, b)).all { it.tag == null })
    }
}
