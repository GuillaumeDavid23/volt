package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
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

    /** A meal without a charge is in the total and the arrival, not in the charging time. */
    @Test
    fun theMealIsInTheArrival() {
        val board = TripOptions { 35 * 60.0 }.apply { reset(1) }
        board.settle(option(0, true, 3 * 3600.0, listOf(royan[0]), 10.0, TollInfo.None))
        val shown = TripSheet.of(board, 62.0, emptyList())!!.shown
        assertEquals(4 * 3600.0 + 20 * 60.0, shown.totalS, 0.0)
        assertEquals((4 * 3600L + 20 * 60) * 1000, shown.arrivalMs(0))
        assertEquals(45 * 60.0, shown.chargeS, 0.0)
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
    fun theTollIsWeighedAgainstTheTimeItSaves() {
        val toll = option(0, true, 80 * 60.0, emptyList(), 6.0, TollInfo.Tolled(60.0))
        val free = option(1, false, 100 * 60.0, emptyList(), 5.0, TollInfo.None)
        val slow = option(2, false, 110 * 60.0, emptyList(), 5.0, TollInfo.None)
        fun cards(price: TollEstimate?): List<TripSheet.RouteCard> {
            val tolled = toll.copy(tollPrice = price)
            return TripSheet.cards(tolled, listOf(tolled, free, slow))
        }
        val cards = cards(TollEstimate.Priced(9.5, listOf("grid")))
        val trade = cards[0].trade!!
        assertEquals(TollTrade(20, 10.5), trade)
        assertEquals(0.525, trade.eurPerMinute!!, 1e-9)
        assertEquals(trade, cards[1].trade)
        assertNull("only the best toll-free route", cards[2].trade)
        assertEquals(-10.5, cards[1].vsShown!!.eurMore!!, 1e-9)
        assertEquals("energy alone", -1.0, cards[1].vsShown!!.energyEurMore!!, 1e-9)

        // A toll nobody priced is no 0 €: no total, no trade, nobody the cheapest.
        for (unknown in listOf(null, TollEstimate.Unknown("x"), TollEstimate.Partial(4.0, listOf("A")))) {
            val blind = cards(unknown)
            assertTrue(blind[0].option.totalCost is Money.Unknown)
            assertTrue(blind.all { it.trade == null && it.tag != TripSheet.Tag.CHEAPEST })
            assertNull(blind[1].vsShown!!.eurMore)
        }
        assertNull("no time saved", TollTrade(-2, 3.0).eurPerMinute)
        assertNull("no money paid", TollTrade(5, -1.0).eurPerMinute)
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

    /** Guillaume's three proposals: two without toll, one with. Each card says at once why it is there. */
    @Test
    fun everyProposalSaysItsReason() {
        val best = option(0, true, 100 * 60.0, emptyList(), 5.0, TollInfo.None)
        val other = option(1, false, 105 * 60.0, emptyList(), 5.1, TollInfo.None)
        val toll = option(2, false, 80 * 60.0, emptyList(), 5.2, TollInfo.Tolled(60.0))
        val ways = listOf(
            RouteWay(listOf("N 25", "D 2"), 0.0),
            RouteWay(listOf("D 929"), 0.0),
            RouteWay(listOf("A 29"), 450.0),
        )
        val cards = TripSheet.cards(best, listOf(best, other, toll), ways)
        assertEquals(
            listOf(TripSheet.Tag.FASTEST_NO_TOLL, TripSheet.Tag.NO_TOLL, TripSheet.Tag.FASTEST),
            cards.map { it.tag },
        )
        assertEquals(ways.map { it.roads }, cards.map { it.roads })
        val (none, mostly) = RouteWay.Motorway.NONE to RouteWay.Motorway.MOSTLY
        assertEquals(listOf(none, none, mostly), cards.map { it.motorway })
    }

    @Test
    fun aTollThatBringsNothingIsNotProposed() {
        val free = option(0, true, 80 * 60.0, emptyList(), 5.0, TollInfo.None)
        val toll = option(1, false, 78 * 60.0, emptyList(), 5.0, TollInfo.Tolled(60.0))
        assertTrue(TripSheet.cards(free, listOf(free, toll)).isEmpty())
        // Shown, it stays with the route that spares it; a charge spared is a reason too.
        val shown = toll.copy(active = true, checked = true)
        assertEquals(2, TripSheet.cards(shown, listOf(free.copy(active = false, checked = false), shown)).size)
        val charging = option(0, true, 80 * 60.0 - 45 * 60.0, royan.take(1), 5.0, TollInfo.None)
        assertEquals(2, TripSheet.cards(charging, listOf(charging, toll)).size)
    }

    @Test
    fun theShownTollGivesWayToATollFreeRouteItHardlyBeats() {
        fun preferred(tollMin: Int, freeMin: Int, freeStops: List<TripStop> = emptyList()): TripOption? {
            val shown = option(0, true, tollMin * 60.0, emptyList(), 5.0, TollInfo.Tolled(60.0))
            val free = option(1, false, freeMin * 60.0, freeStops, 7.0, TollInfo.None)
            return TripOptions().apply {
                reset(1)
                offer(listOf(shown.copy(checked = false), free))
                settle(shown)
            }.preferred()
        }
        assertEquals(1, preferred(76, 80)?.variant)
        assertNull("6 min saved out of 80", preferred(74, 80))
        assertEquals("8 min saved out of 5 h", 1, preferred(292, 300)?.variant)
        assertNull("one more charge", preferred(76, 30, royan.take(1)))
    }

    @Test
    fun aTolledRouteKeptForItsComfortSaysItsToll() {
        val free = option(0, true, 80 * 60.0, emptyList(), 5.0, TollInfo.None)
        val toll = option(1, false, 85 * 60.0, emptyList(), 5.0, TollInfo.Tolled(60.0))
        val ways = listOf(RouteWay(listOf("D 1"), 0.0), RouteWay(listOf("A 1"), 500.0))
        assertEquals(
            listOf(TripSheet.Tag.FASTEST, TripSheet.Tag.TOLL),
            TripSheet.cards(free, listOf(free, toll), ways).map { it.tag },
        )
    }

    @Test
    fun waysThatTellNothingApartAreNotSaid() {
        val a = option(0, true, 3600.0, emptyList(), null, TollInfo.None)
        val b = option(1, false, 3900.0, emptyList(), null, TollInfo.None)
        val same = RouteWay(listOf("A 1"), 500.0)
        val cards = TripSheet.cards(a, listOf(a, b), listOf(same, same.copy(motorwayKm = 480.0)))
        assertTrue(cards.all { it.roads.isEmpty() && it.motorway == null })
        // Unknown figures say nothing, a route without its way neither.
        val unknown = TripSheet.cards(a, listOf(a, b), listOf(same.copy(motorwayKm = null)))
        assertTrue(unknown.all { it.motorway == null })
        assertEquals(listOf("A 1"), unknown[0].roads)
    }

    @Test
    fun aRouteWithoutAnyChargeToPlanIsComparedFromTheRouterAlone() {
        val unknown = Money.unknown("fuel")
        fun drive(variant: Int, active: Boolean, min: Int, tolledKm: Double) = TripOption.drive(
            TripOptionId(0, variant),
            RouteVariant(active, RouteFacts(120.0, min * 60.0, tolledKm)),
            unknown,
        )
        val shown = drive(0, true, 100, 0.0)
        val cards = TripSheet.cards(shown, listOf(shown, drive(1, false, 80, 90.0), drive(2, false, 105, 0.0)))
        assertEquals(
            listOf(TripSheet.Tag.FASTEST_NO_TOLL, TripSheet.Tag.FASTEST, TripSheet.Tag.NO_TOLL),
            cards.map { it.tag },
        )
        assertEquals(20, cards[1].vsShown!!.minutesSaved)
        assertNull(cards[1].vsShown!!.energyEurMore)
        assertNull(cards[0].option.arrivalSocPercent)
    }
}
