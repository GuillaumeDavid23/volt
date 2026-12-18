package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Amiens 30 %, Alpha 4 candidate 3 (log A5-amiens30-volt.txt): route 0 (59 km, tolls) planned with one charge, route 1
 * (52 km, no toll) estimated without charge and switched to. The variant was selected among the routes through the
 * charger, the rebuild without the stop fell back on route 0, and route 0 was settled with route 1's plan: header
 * « no charging stop, 6 % on arrival » (the check of route 0, 30 → 6 %), card « Not reachable at this level ».
 */
class Campagne3A5Test {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)

    /** Route 0 as checked in the log: 59 km, about 11 kWh from 30 %. */
    private val route0 = (1..59).map { RouteSegment(1.0, 106.0) }

    /** Route 1: 52 km on slower roads, the planner's estimate needs no charge. */
    private val route1 = (1..52).map { RouteSegment(1.0, 70.0) }

    private val izivia = StationOnRoute(
        ChargingStation("izivia", "Izivia", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
        32.0,
        0.3,
    )

    private fun key(variant: Int) = TripKey(
        TripKey.startPlace(50.258, 2.019),
        "49.8940,2.2957",
        emptyList(),
        "e208",
        46.3,
        30,
        DataOrigin.MANUAL,
        "car",
        variant,
        PlannerPreferences(),
        "2026-12-15",
    )

    private fun lengthKm(route: List<RouteSegment>) = route.sumOf { it.lengthKm }

    @Test
    fun theLogFiguresAreReproduced() {
        val planner = EVRoutePlanner(profile, estimator)
        assertEquals(1, planner.plan(route0, 30.0, listOf(izivia)).stops.size)
        val plan1 = planner.plan(route1, 30.0, listOf(izivia))
        assertTrue(plan1.feasible && plan1.stops.isEmpty())
        // Route 0 without its charge: 30 → about 6 %, below the floor once its spread is counted.
        val check0 = PlanCheck.run(route0, emptyList(), emptyList(), 30.0, profile, estimator)
        assertEquals(6.0, check0.arrivalSocPercent, 1.5)
        assertFalse(check0.comfortable)
    }

    /** The plan of route 1 is never settled on route 0: the built route is planned again, and gets its charge. */
    @Test
    fun aPlanMadeOnAnotherRouteIsPlannedAgainOnTheBuiltOne() {
        val planner = EVRoutePlanner(profile, estimator)
        val p = TripPreparation()
        val g = p.request(key(1))
        p.routeBuilt(g, BatteryInput.Use(30.0, DataOrigin.MANUAL), reachesAlone = true)
        assertFalse(p.planned(g, planner.plan(route1, 30.0, listOf(izivia))))
        assertTrue(p.state is PrepState.Ready)
        // The router rebuilt route 0 without stops.
        val check0 = PlanCheck.run(route0, emptyList(), emptyList(), 30.0, profile, estimator, p.prefs)
        assertFalse(TripPreparation.sameRoute(lengthKm(route1), lengthKm(route0)))
        assertTrue(p.settledWithoutStops(g, check0, sameRoute = false))
        assertTrue(p.state is PrepState.Planning)
        // Planned on route 0: one charge, through the router and its check as usual.
        assertTrue(p.planned(g, planner.plan(route0, 30.0, listOf(izivia), p.prefs)))
        assertTrue(p.state is PrepState.Finalizing)
    }

    /** On the route planned, a check that misses the margins plans again: never « no charging stop » and unreachable. */
    @Test
    fun aRouteWithoutStopsShortOfTheMarginsIsNeverShownReadyWithoutCharge() {
        val p = TripPreparation()
        val g = p.request(key(0))
        p.routeBuilt(g, BatteryInput.Use(30.0, DataOrigin.MANUAL), reachesAlone = true)
        p.planned(g, fr.hexoria.volt.ev.ChargePlan(true, emptyList(), 15.0, 3240.0, 0.0))
        val short = PlanCheck.run(route0, emptyList(), emptyList(), 30.0, profile, estimator, p.prefs)
        assertTrue(p.settledWithoutStops(g, short, sameRoute = true))
        assertTrue(p.prefs.arrivalMinSocPercent > PlannerPreferences().arrivalMinSocPercent)
        // A check that holds settles the trip with that check, once.
        p.planned(g, fr.hexoria.volt.ev.ChargePlan(true, emptyList(), 15.0, 3240.0, 0.0))
        val fine = PlanCheck.run(route1.take(8), emptyList(), emptyList(), 30.0, profile, estimator, p.prefs)
        assertFalse(p.settledWithoutStops(g, fine, sameRoute = true))
        assertEquals(fine, (p.state as PrepState.Ready).check)
    }

    @Test
    fun aRebuildOfTheSameRoadIsTheSameRoute() {
        assertTrue(TripPreparation.sameRoute(59.0, 59.3))
        assertTrue(TripPreparation.sameRoute(600.0, 604.0))
        assertFalse(TripPreparation.sameRoute(52.0, 59.0))
    }

    @Test
    fun anOlderRequestIsLeftAlone() {
        val p = TripPreparation()
        val g = p.request(key(0))
        p.routeBuilt(g, BatteryInput.Use(30.0, DataOrigin.MANUAL), reachesAlone = true)
        p.planned(g, fr.hexoria.volt.ev.ChargePlan(true, emptyList(), 15.0, 3240.0, 0.0))
        p.request(key(1))
        val check = PlanCheck.run(route0, emptyList(), emptyList(), 30.0, profile, estimator)
        assertFalse(p.settledWithoutStops(g, check, sameRoute = false))
    }
}
