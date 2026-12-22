package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Alpha 4 emulator campaign (17/12), A1 and A5: the preparation state and the default route. */
class Campagne1Test {
    private fun key(soc: Int) = TripKey(
        TripKey.startPlace(50.250, 2.040),
        "49.8940,2.2957",
        emptyList(),
        "e208",
        46.3,
        soc,
        DataOrigin.MANUAL,
        "car",
        0,
        PlannerPreferences(),
        "2026-12-15",
    )

    private val izivia = ChargeStop(
        StationOnRoute(
            ChargingStation("izivia", "Izivia", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
            32.0,
            0.3,
        ),
        22.0,
        27.0,
        420.0,
    )
    private val oneStop = ChargePlan(true, listOf(izivia), 15.0, 3240.0, 420.0)
    private val noStop = ChargePlan(true, emptyList(), 28.0, 3240.0, 0.0)

    private fun use(soc: Double) = BatteryInput.Use(soc, DataOrigin.MANUAL)

    /** A1: 30 % plans a charge, 50 % none; the route rebuilt without the old charger must be settled, once. */
    @Test
    fun amiens30Then50SettlesTheRouteWithoutTheOldCharger() {
        val p = TripPreparation()
        val g30 = p.request(key(30))
        p.routeBuilt(g30, use(30.0), reachesAlone = false)
        assertTrue(p.planned(g30, oneStop))
        assertFalse(p.checked(g30, PlanCheckResult(emptyList(), true, true, 0.0)))
        assertTrue(p.state is PrepState.Ready)

        val g50 = p.request(key(50))
        p.routeBuilt(g50, use(50.0), reachesAlone = true)
        // No stop: ready at once, but the IZIVIA stop of the 30 % plan is still on the route.
        assertFalse(p.planned(g50, noStop))
        assertEquals(PrepState.Ready(g50, noStop, null), p.state)
        p.clearingStops(g50)
        // The route without it is built: the app settles that route (summary, cards, figures), only once.
        assertTrue(p.stopsCleared(g50))
        assertFalse(p.stopsCleared(g50))
    }

    @Test
    fun aClearingOfAnOlderRequestIsNotSettled() {
        val p = TripPreparation()
        val g1 = p.request(key(50))
        p.routeBuilt(g1, use(50.0), reachesAlone = true)
        p.planned(g1, noStop)
        p.clearingStops(g1)
        val g2 = p.request(key(60))
        assertFalse(p.stopsCleared(g1))
        assertFalse(p.stopsCleared(g2))
    }

    @Test
    fun clearingIsOnlyForAPlanWithoutStops() {
        val p = TripPreparation()
        val g = p.request(key(30))
        p.routeBuilt(g, use(30.0), reachesAlone = false)
        p.planned(g, oneStop)
        p.clearingStops(g)
        assertFalse(p.stopsCleared(g))
    }

    /** A2: a replacement goes back to the route through the chargers and its check, in the same request. */
    @Test
    fun aReplacementFinalizesTheSameRequest() {
        val p = TripPreparation()
        val g = p.request(key(96))
        p.routeBuilt(g, use(96.0), reachesAlone = false)
        p.planned(g, oneStop)
        assertFalse(p.replaced(g, noStop))
        p.checked(g, PlanCheckResult(emptyList(), true, true, 0.0))
        assertTrue(p.replaced(g, oneStop))
        assertEquals(PrepState.Finalizing(g, oneStop), p.state)
        assertFalse(p.replaced(g + 1, oneStop))
    }

    @Suppress("LongParameterList")
    private fun option(
        variant: Int,
        driveMin: Int,
        stops: List<ChargeStop>,
        eur: Double,
        toll: TollInfo,
        checked: Boolean,
        active: Boolean = checked,
    ) = TripOption(
        TripOptionId(7, variant),
        active,
        driveMin * 60.0,
        if (variant == 0) 61.0 else 52.0,
        stops.map { TripStop(it, 1800.0) },
        15.0,
        true,
        Money.Known(eur, Provenance.ESTIMATED),
        toll,
        checked,
    )

    /** A5: shown 1 h 04 with a 7-min charge and 1,78 €; the other 1 h 02 without charge, 1,11 €, no toll. */
    @Test
    fun amiens30TheRouteWithoutChargeIsPreferred() {
        val board = TripOptions()
        board.reset(7)
        val shown = option(0, 57, listOf(izivia), 1.78, TollInfo.Tolled(20.0), checked = true)
        val other = option(1, 62, emptyList(), 1.11, TollInfo.None, checked = false)
        assertTrue(board.settle(shown))
        assertTrue(board.offer(listOf(shown, other)))
        assertEquals(64, (shown.totalS / 60).toInt())
        assertEquals(other.id, board.preferred()?.id)
    }

    @Test
    fun noSwitchWhenTheShownRouteIsFasterOrTheOtherAddsAToll() {
        val board = TripOptions()
        board.reset(7)
        val shown = option(0, 50, emptyList(), 1.2, TollInfo.None, checked = true)
        board.settle(shown)
        // Faster in total.
        board.offer(listOf(shown, option(1, 55, emptyList(), 1.0, TollInfo.None, checked = false)))
        assertNull(board.preferred())
        // As fast, cheaper, but with a toll the shown route avoids.
        board.offer(listOf(shown, option(1, 45, emptyList(), 0.5, TollInfo.Tolled(30.0), checked = false)))
        assertNull(board.preferred())
    }

    @Test
    fun noSwitchBeforeTheShownRouteIsChecked() {
        val board = TripOptions()
        board.reset(7)
        val shown = option(0, 57, listOf(izivia), 1.78, TollInfo.Tolled(20.0), checked = false, active = true)
        board.offer(listOf(shown, option(1, 62, emptyList(), 1.11, TollInfo.None, checked = false)))
        assertNull(board.preferred())
    }

    @Test
    fun aClearlyFasterRouteWithTheSameStopsIsPreferred() {
        val board = TripOptions()
        board.reset(7)
        val shown = option(0, 70, emptyList(), 1.0, TollInfo.None, checked = true)
        board.settle(shown)
        board.offer(listOf(shown, option(1, 60, emptyList(), 1.0, TollInfo.None, checked = false)))
        assertEquals(1, board.preferred()?.variant)
    }
}
