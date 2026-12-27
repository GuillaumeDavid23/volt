package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.energy.EnergyFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rural start → next town from 20 % at 2 °C (18/12, docs site/moteur/ANOMALIES_HESDIN_ROYAN.md §1): the planner dropped
 * a last top-up two kilometres before arriving (arrival at the charger margin), the route check wanted the
 * destination margin, and two retries with raised margins brought back a longer stop (14 → 22 %, 7 min) at the
 * same place. SYNTHETIC flat route of 17 km, e-208 2020 physics at 2 °C.
 */
class HesdinTopUpTest {
    private val profile = EnergyFixtures.E208
    private val estimator = EnergyFixtures.at(2.0)
    private val planner = EVRoutePlanner(profile, estimator)
    private val route = (1..17).map { RouteSegment(1.0, 70.0) }

    private fun charger(km: Double) = StationOnRoute(
        ChargingStation("action", "Action", 0.0, 0.0, 50.0, setOf(Connector.CCS), source = "t"),
        km,
        0.2,
    )

    private fun validate(start: Double, station: StationOnRoute): Pair<RouteValidation.Result, Int> {
        var plans = 0
        val v = RouteValidation.validate(route, start, profile, estimator, PlannerPreferences()) {
            plans++
            planner.plan(route, start, listOf(station), it)
        }
        return v to plans
    }

    @Test
    fun aTopUpTwoKilometresBeforeArrivingIsNotBroughtBackByTheRetries() {
        val (v, plans) = validate(START, charger(15.0))
        assertEquals("one plan, no retry", 1, plans)
        assertTrue(v.plan.stops.isEmpty())
        assertNotNull(v.plan.relaxedArrivalPercent)
        val arrival = v.check!!.arrivalSocPercent
        assertTrue("arrival $arrival", arrival > PlannerPreferences().stationMinSocPercent && arrival < 15.0)
        // Said as it is: under the driver's 15 % reserve, never « within reserve ».
        val below = v.status as EnergyStatus.BelowReserve
        assertEquals(15.0, below.reservePercent, 1e-9)
    }

    @Test
    fun thePreparationJudgesTheArrivalWithThePlanMargin() {
        val prep = TripPreparation()
        val gen = prep.request(
            TripKey(
                TripKey.startPlace(50.250, 2.040),
                "50.3740,2.0360",
                emptyList(),
                "car-1",
                46.3,
                START.toInt(),
                DataOrigin.MANUAL,
                "car",
                0,
                PlannerPreferences(),
                "2026-12-18",
            ),
        )
        prep.routeBuilt(gen, BatteryInput.Use(START, DataOrigin.MANUAL), reachesAlone = false)
        val plan = planner.plan(route, START, listOf(charger(15.0)), prep.prefs)
        prep.planned(gen, plan)
        assertTrue(prep.state is PrepState.Ready)
        // What VoltTripPrep.settleWithoutStops runs on the built route: no retry, the trip is ready.
        val check = PlanCheck.run(route, emptyList(), emptyList(), START, profile, estimator, prep.prefs)
        assertFalse(prep.settledWithoutStops(gen, check, sameRoute = true))
        assertTrue(prep.state is PrepState.Ready)
        // The shown verdict is judged against the driver's reserve, not the relaxed margin.
        assertEquals(15.0, prep.configured.arrivalMinSocPercent, 1e-9)
    }

    /** A charger further back is a real stop: the destination margin still plans the charge it needs. */
    @Test
    fun aRealShortfallFurtherBackKeepsItsStop() {
        val (v, _) = validate(START - 2, charger(9.0))
        assertNull(v.plan.relaxedArrivalPercent)
        assertEquals(1, v.plan.stops.size)
        assertEquals(EnergyStatus.WithinReserve, v.status)
    }

    private companion object {
        const val START = 20.0
    }
}
