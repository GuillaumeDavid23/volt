package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.energy.EnergyFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnRouteChargePlannerTest {
    private val estimator = EnergyFixtures.at(15.0)
    private val planner = EnRouteChargePlanner(EnergyFixtures.E208, estimator, PlannerPreferences())
    private val rest = List(60) { RouteSegment(1.0, 90.0) }

    @Suppress("LongParameterList")
    private fun station(
        id: String,
        km: Double,
        kw: Double = 100.0,
        detourKm: Double = 1.0,
        connector: Connector = Connector.CCS,
        availability: Availability = Availability.UNKNOWN,
    ) = StationOnRoute(
        ChargingStation(id, id, km / 100, 0.0, kw, setOf(connector), source = "test", availability = availability),
        km,
        detourKm,
    )

    private fun propose(
        percent: Double,
        stations: List<StationOnRoute>,
        planned: List<StationOnRoute> = emptyList(),
        need: ChargeNeed = ChargeNeed.COMFORT,
    ) = planner.propose(
        EnRouteChargePlanner.Request(rest, percent, stations, planned),
        need,
        ArrivalNow(0, 60.0, percent, percent - 4),
    )

    @Test
    fun aShortStopBringsTheArrivalAboveTheReserve() {
        val p = propose(12.0, listOf(station("a", 8.0), station("b", 30.0), station("c", 40.0)))
        val stop = p.first!!
        assertTrue("arrival ${p.arrivalPercent}", p.arrivalPercent!! in 22.5..30.0)
        assertTrue("charge ${stop.chargeTimeS}", stop.chargeTimeS in 60.0..900.0)
        assertTrue(p.detourS > 0)
        assertEquals(12.0, p.arrivalWithoutPercent, 0.0)
        assertNotNull(p.backup)
        assertTrue(p.backup!!.station.id != stop.stationOnRoute.station.id)
    }

    @Test
    fun aHiddenSlowChargerIsProposedOnlyWithoutAFasterOne() {
        val hiding = EnRouteChargePlanner(
            EnergyFixtures.E208,
            estimator,
            PlannerPreferences(choice = ChargeChoicePrefs(hideSlow = true)),
        )
        fun first(vararg stations: StationOnRoute) = hiding.propose(
            EnRouteChargePlanner.Request(rest, 12.0, stations.toList()),
            ChargeNeed.COMFORT,
            ArrivalNow(0, 60.0, 12.0, 8.0),
        ).first?.stationOnRoute?.station?.id
        val slow = station("11", 8.0, kw = 11.0, connector = Connector.TYPE2)
        val at22 = station("22", 20.0, kw = 22.0, connector = Connector.TYPE2)
        assertEquals("11", first(slow))
        assertEquals("the same power for this car", "22", first(slow, at22))
        val passed = EnRouteChargePlanner.Request(rest, 12.0, listOf(station("a", 8.0), slow.copy(routeKm = 30.0)))
        assertEquals(8.0, hiding.lastStationKm(passed)!!, 0.0)
        assertEquals(30.0, planner.lastStationKm(passed)!!, 0.0)
    }

    @Test
    fun theLevelNowGivesTheArrivalOnScreen() {
        val r = EnRouteChargePlanner.Request(rest, 12.0, emptyList())
        assertEquals(12.0, planner.percentAt(r, 60.0), 1e-6)
        assertTrue(planner.percentAt(r, 0.0) > 25.0)
    }

    @Test
    fun aStationOutOfReachOfServiceOrOfPlugIsNotProposed() {
        val wrong = listOf(
            station("out", 10.0, availability = Availability.OUT_OF_SERVICE),
            station("plug", 12.0, connector = Connector.CHADEMO),
            station("passing", 0.5),
        )
        val p = propose(12.0, wrong)
        assertNull(p.first)
        assertNull(p.arrivalPercent)
        assertNull(p.backup)
        // −15 % at the destination: the battery is empty well before km 50.
        val far = propose(-15.0, listOf(station("far", 50.0)), need = ChargeNeed.BREAKDOWN)
        assertNull(far.first)
    }

    @Test
    fun aSlowChargerOnlyWhenNothingFasterHelps() {
        val slow = station("slow", 10.0, kw = 22.0)
        assertEquals("fast", propose(-3.0, listOf(slow, station("fast", 20.0))).first!!.stationOnRoute.station.id)
        assertEquals("slow", propose(-3.0, listOf(slow)).first!!.stationOnRoute.station.id)
    }

    @Test
    fun plannedStopsStayAndAreNotAddedTwice() {
        val planned = station("planned", 35.0)
        val p = propose(-40.0, listOf(station("a", 8.0), planned, station("b", 50.0)), listOf(planned))
        assertTrue(p.added.none { it.stationOnRoute.station.id == "planned" })
    }

    @Test
    fun theProposalFollowsTheCarThenGoesAway() {
        val p = propose(12.0, listOf(station("a", 8.0)))
        val later = p.after(5.0, ChargeNeed.COMFORT, ArrivalNow(0, 55.0, 11.0, 7.0))!!
        assertEquals(3.0, later.first!!.stationOnRoute.routeKm, 1e-9)
        assertEquals(p.arrivalPercent!! - 1.0, later.arrivalPercent!!, 1e-9)
        assertEquals(11.0, later.arrivalWithoutPercent, 0.0)
        assertNull(p.after(7.8, ChargeNeed.COMFORT, ArrivalNow(0, 52.0, 11.0, 7.0)))
    }

    /** Emulator, 28/12: a charger found long before was still proposed « then -42 % at the next stop ». */
    @Test
    fun aProposalTheBatteryNoLongerAllowsGoesAway() {
        val p = propose(2.0, listOf(station("a", 30.0)))
        fun after(percent: Double) = p.after(5.0, ChargeNeed.BREAKDOWN, ArrivalNow(0, 55.0, percent, percent - 4))
        assertTrue(after(1.0)!!.arrivalPercent!! > 0)
        assertNull("not reached any more, or not far enough with it", after(-50.0))
    }

    /** The same day: 0 % at the next charger, and still 12 % at the destination. */
    @Test
    fun aChargeOutOfReachPromisesNothing() {
        val end = ArrivalNow(0, 60.0, -90.0, -99.0)
        assertTrue(planner.at(rest, 20.0, end).percent < 0)
        assertTrue(planner.afterCharges(rest, listOf(ChargeAhead(20.0, 80.0)), end) < 0)
    }

    @Test
    fun theLevelAtThePlannedStopComesFromTheOneAtTheDestination() {
        val atStop = planner.at(rest, 20.0, ArrivalNow(0, 60.0, -10.0, -16.0))
        val request = EnRouteChargePlanner.Request(rest, -10.0, emptyList())
        assertEquals(planner.percentAt(request, 20.0), atStop.percent, 1e-6)
        assertTrue(atStop.atStop)
        // A third of the energy, a third of the doubt.
        assertEquals(2.0, atStop.percent - atStop.prudentPercent, 0.2)
        assertEquals(20.0, EnRouteChargePlanner.until(rest, 20.0).sumOf { it.lengthKm }, 1e-9)
        assertEquals(60.0, EnRouteChargePlanner.until(rest, 80.0).sumOf { it.lengthKm }, 1e-9)
    }

    @Test
    fun theLastUsefulStationIsWhereTheBatteryStillReaches() {
        val stations = listOf(station("a", 8.0), station("b", 30.0), station("c", 55.0))
        val fine = EnRouteChargePlanner.Request(rest, 12.0, stations)
        assertEquals(55.0, planner.lastStationKm(fine)!!, 0.0)
        val short = EnRouteChargePlanner.Request(rest, -10.0, stations)
        assertEquals(8.0, planner.lastStationKm(short)!!, 0.0)
        assertNull(planner.lastStationKm(EnRouteChargePlanner.Request(rest, 12.0, emptyList())))
    }

    @Test
    fun aTripThatUsesMoreThanExpectedChargesMore() {
        val thirsty = EnRouteChargePlanner(EnergyFixtures.E208, estimator.withTripRatio(1.25), PlannerPreferences())
        val r = EnRouteChargePlanner.Request(rest, 12.0, listOf(station("a", 8.0)))
        assertEquals(1.25, estimator.withTripRatio(1.25).routeKwh(rest) / estimator.routeKwh(rest), 1e-6)
        assertNotNull(thirsty.propose(r, ChargeNeed.COMFORT, ArrivalNow(0, 60.0, 12.0, 8.0)).first)
    }

    /** Levels shown on the road: they were the plan's from the start to the end of the guidance. */
    @Test
    fun theLevelsAheadMoveWithTheLevelNow() {
        val points = estimator.routeKwh(rest) / EnergyFixtures.E208.usableCapacityKwh * 100
        fun ahead(levelNow: Double, km: Double, use: Double = 1.0): Pair<Double, Double> {
            val left = ChargeReplanner.remaining(rest, km)
            val model = estimator.withTripRatio(use)
            val now = EnRouteChargePlanner(EnergyFixtures.E208, model, PlannerPreferences())
            val used = model.routeKwh(left) / EnergyFixtures.E208.usableCapacityKwh * 100
            val end = ArrivalNow(0, 60.0 - km, levelNow - used, levelNow - used - 3)
            val stop = 40.0 - km
            return now.at(left, stop, end).percent to now.afterCharges(left, listOf(ChargeAhead(stop, 60.0)), end)
        }
        val (stopAtStart, endAtStart) = ahead(50.0, 0.0)
        // As planned: the same figures all along.
        val (stopLater, endLater) = ahead(50.0 - points / 2, 30.0)
        assertEquals(stopAtStart, stopLater, 0.5)
        assertEquals(endAtStart, endLater, 0.5)
        assertEquals("charged to 60 % 20 km before", 60.0 - points / 3, endAtStart, 0.5)
        // More used than planned: lower at the stop, and lower at the end though the charge makes up for the start.
        val (stopThirsty, endThirsty) = ahead(50.0 - points / 2 - 6, 30.0, use = 1.3)
        assertTrue("$stopThirsty", stopThirsty < stopLater - 6)
        assertTrue("$endThirsty", endThirsty < endLater - 1)
        // A better level than the target: no charge counted, the rest is kept to the end.
        val (stopFull, endFull) = ahead(90.0, 30.0)
        assertTrue(stopFull > 60)
        assertEquals(stopFull - points / 3, endFull, 0.5)
    }

    @Test
    fun everyPlannedChargeCounts() {
        val end = ArrivalNow(0, 60.0, -30.0, -40.0)
        val two = planner.afterCharges(rest, listOf(ChargeAhead(40.0, 50.0), ChargeAhead(20.0, 40.0)), end)
        assertEquals(
            "only the last one decides",
            planner.afterCharges(rest, listOf(ChargeAhead(40.0, 50.0)), end),
            two,
            1e-6,
        )
        assertEquals("none left", -30.0, planner.afterCharges(rest, emptyList(), end), 0.0)
    }
}
