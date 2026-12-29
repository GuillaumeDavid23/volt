package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.StationOnRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPreparationTest {
    private fun key(soc: Int? = 96, finish: String = "45.6240,-1.0290") = TripKey(
        TripKey.startPlace(50.250, 2.040),
        finish,
        emptyList(),
        "car-1",
        46.3,
        soc,
        DataOrigin.MANUAL,
        "car",
        0,
        PlannerPreferences(),
        "2026-12-15",
    )

    private val stop = ChargeStop(
        StationOnRoute(ChargingStation("s", "s", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), 100.0, 1.0),
        12.0,
        70.0,
        1500.0,
    )
    private val withStop = ChargePlan(true, listOf(stop), 20.0, 3600.0, 1500.0)
    private val use = BatteryInput.Use(96.0, DataOrigin.MANUAL)

    private fun check(feasible: Boolean, shortfall: Double) =
        PlanCheckResult(emptyList(), feasible, shortfall <= 0, shortfall)

    @Test
    fun onlyTheFinalResultAllowsStarting() {
        val p = TripPreparation()
        val gen = p.request(key())
        assertFalse(p.canStart)
        p.routeBuilt(gen, use, reachesAlone = false)
        assertEquals(PrepState.Planning(gen, chargingNeeded = true), p.state)
        assertFalse(p.canStart)
        assertTrue(p.planned(gen, withStop))
        assertFalse(p.canStart)
        assertFalse(p.checked(gen, check(true, 0.0)))
        assertTrue(p.canStart)
        assertTrue(p.state is PrepState.Ready)
    }

    @Test
    fun anOldAnswerIsNeverApplied() {
        val p = TripPreparation()
        val first = p.request(key())
        p.routeBuilt(first, use, false)
        val second = p.request(key(finish = "43.0000,1.0000"))
        assertFalse(p.planned(first, withStop))
        assertEquals(PrepState.Routing(second), p.state)
    }

    @Test
    fun noLevelMeansAskingNotGuessing() {
        val p = TripPreparation()
        val gen = p.request(key(soc = null))
        val stale = BatteryState(62.0, 0, DataOrigin.MANUAL)
        p.routeBuilt(gen, BatteryInput.choose(stale, usable = false, assumeFull = false), null)
        assertEquals(PrepState.NeedsBattery(gen, 62.0), p.state)
        val full = BatteryInput.choose(null, usable = false, assumeFull = true) as BatteryInput.Use
        assertTrue(full.assumedFull)
        assertEquals(100.0, full.socPercent, 0.0)
    }

    @Test
    fun aShortRouteCheckRaisesTheMarginsTwiceThenGivesUp() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, false)
        p.planned(gen, withStop)
        assertTrue(p.checked(gen, check(true, 4.0)))
        assertEquals(15.0, p.prefs.stationMinSocPercent, 1e-9)
        p.planned(gen, withStop)
        assertTrue(p.checked(gen, check(false, 3.0)))
        p.planned(gen, withStop)
        assertFalse(p.checked(gen, check(false, 3.0)))
        assertEquals(PrepState.Unreachable(gen, PrepState.Reason.ROUTE_CHECK_FAILED), p.state)
    }

    @Test
    fun aFailedBuildThroughTheChargersIsAFinalAnswer() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, false)
        p.planned(gen, withStop)
        assertFalse(p.canStart)
        p.buildFailed(gen)
        assertEquals(PrepState.Unreachable(gen, PrepState.Reason.ROUTE_FAILED), p.state)
        // Warned, the driver can still be guided.
        assertTrue(p.canStart)
    }

    @Test
    fun aLowFirstLegIsCheckedWithItsOwnMargin() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, false)
        p.planned(gen, withStop.copy(stops = listOf(stop.copy(arrivalSocPercent = 7.0)), lowFirstLeg = true))
        assertEquals(7.0, p.prefs.firstLegMinSocPercent!!, 1e-9)
    }

    @Test
    fun keysChangeWithEveryInput() {
        assertEquals(key(), key())
        assertNotEquals(key(), key(soc = 50))
        assertNotEquals(key(), key().copy(vehicleId = "car-2"))
        assertNotEquals(key(), key().copy(userStops = listOf("49.0000,1.0000")))
        assertNotEquals(key(), key().copy(variant = 1))
        // A few metres of GPS drift at the start do not restart the plan.
        assertEquals(TripKey.startPlace(50.2501, 2.0401), TripKey.startPlace(50.2503, 2.0403))
    }

    @Test
    fun uselessStopsAreRemovedOncePerRequest() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, reachesAlone = false)
        assertTrue(p.planned(gen, withStop))
        assertTrue(p.canPrune(gen))
        val lighter = withStop.copy(stops = emptyList(), chargeTimeS = 0.0)
        assertTrue(p.pruned(gen, lighter))
        assertEquals(PrepState.Finalizing(gen, lighter), p.state)
        assertFalse(p.canPrune(gen))
        assertFalse(p.pruned(gen, lighter))
        // The route without the stop is a little short of the margin, still above the floor: ready, shown as tight,
        // never planned again into the same useless stop.
        assertFalse(p.checked(gen, check(true, 2.0)))
        assertEquals(PrepState.Ready(gen, lighter, check(true, 2.0)), p.state)
        // A new request may prune again.
        val next = p.request(key(soc = 80))
        assertTrue(p.canPrune(next))
    }

    @Test
    fun anUnfeasibleRouteAfterPruningIsPlannedAgain() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, reachesAlone = false)
        p.planned(gen, withStop)
        p.pruned(gen, withStop.copy(stops = emptyList()))
        assertTrue(p.checked(gen, check(false, 12.0)))
        assertTrue(p.state is PrepState.Planning)
    }

    @Test
    fun aRoundingShortfallKeepsThePlanInsteadOfRaisingEveryMargin() {
        // A rounding shortfall above the hard floor: no margin raised by 2 points for a hundredth of a point.
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, false)
        assertTrue(p.planned(gen, withStop))
        assertFalse(p.checked(gen, check(true, 0.06)))
        assertTrue(p.state is PrepState.Ready)
        assertEquals(PlannerPreferences(), p.prefs)
    }

    /** The driver said yes to these stops: a cabin to warm again took a point, and other ones replaced them. */
    @Test
    fun acceptedStopsAreNotChangedForAPointOfMargin() {
        fun again(feasible: Boolean, shortfall: Double, accepted: Boolean = true): Boolean {
            val p = TripPreparation()
            val gen = p.request(key())
            p.routeBuilt(gen, use, false)
            assertTrue(p.planned(gen, withStop))
            return p.checked(gen, check(feasible, shortfall), accepted = accepted)
        }
        assertFalse(again(true, 1.01))
        assertTrue("a plan of VoltNav's own is made again", again(true, 1.01, accepted = false))
        assertTrue("really short", again(true, TripPreparation.ACCEPTED_SHORTFALL_PERCENT + 0.1))
        assertTrue("under the floor", again(false, 1.01))
    }

    @Test
    fun aRealShortfallStillPlansAgainAndAToleranceNeverBeatsTheFloor() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, false)
        assertTrue(p.planned(gen, withStop))
        assertTrue(p.checked(gen, check(true, TripPreparation.SHORTFALL_TOLERANCE_PERCENT + 0.1)))
        assertFalse(TripPreparation.holds(check(false, 0.1)))
    }

    @Test
    fun everyNewPlanOfARequestHasItsRoadDetoursChecked() {
        // Amiens to Annecy, summer: the charger chosen in place of a bad one was on the other carriageway too
        // (Relais de Creux Moreau, A6: 77 km driven for 0.4 km estimated) and was never checked.
        val p = TripPreparation()
        val gen = p.request(key())
        repeat(TripPreparation.MAX_DETOUR_PASSES) {
            assertTrue(p.detourCheckAllowed(gen))
            p.detourReplanned(gen)
        }
        assertFalse(p.detourCheckAllowed(gen))
        val next = p.request(key(soc = 80))
        assertFalse(p.detourCheckAllowed(gen))
        assertTrue(p.detourCheckAllowed(next))
    }

    @Test
    fun aKeptRoundingShortfallIsNotShownUnderTheReserve() {
        fun arriving(level: Double): PlanCheckResult {
            val leg = Leg(0.0, 100.0, 10.0, 80.0, level, null, null, 0.0)
            return PlanCheckResult(listOf(leg), true, false, 15.0 - level)
        }
        assertEquals(EnergyStatus.WithinReserve, RouteValidation.status(arriving(14.94), PlannerPreferences()))
        assertTrue(RouteValidation.status(arriving(14.0), PlannerPreferences()) is EnergyStatus.BelowReserve)
    }

    @Test
    fun anUnreachableChargerIsLeftOutAFewTimesThenTheTripFails() {
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, reachesAlone = false)
        repeat(TripPreparation.MAX_UNREACHABLE_PASSES) {
            assertTrue(p.planned(gen, withStop))
            assertTrue(p.leaveOutUnreachable(gen))
            assertEquals(PrepState.Planning(gen, chargingNeeded = true), p.state)
        }
        assertTrue(p.planned(gen, withStop))
        assertFalse(p.leaveOutUnreachable(gen))
        assertEquals(PrepState.Unreachable(gen, PrepState.Reason.ROUTE_FAILED), p.buildFailed(gen))
        // A new request has its passes again; an old generation never changes the state.
        val next = p.request(key(soc = 80))
        p.routeBuilt(next, use, reachesAlone = false)
        assertTrue(p.planned(next, withStop))
        assertFalse(p.leaveOutUnreachable(gen))
        assertTrue(p.leaveOutUnreachable(next))
    }

    @Test
    fun theChargerFarthestFromTheRouteIsSuspectedFirstNeverTheDriversOwn() {
        fun at(id: String, detourKm: Double) = stop.copy(
            stationOnRoute = stop.stationOnRoute.copy(
                station = stop.stationOnRoute.station.copy(id = id),
                detourKm = detourKm,
            ),
        )
        val stops = listOf(at("a", 0.4), at("b", 2.6), at("c", 2.6), at("d", 1.0))
        assertEquals(2, UnreachableStop.suspect(stops, RefusedRoutes()) { false })
        assertEquals(1, UnreachableStop.suspect(stops, RefusedRoutes()) { it.stationOnRoute.station.id == "c" })
        assertEquals(null, UnreachableStop.suspect(stops, RefusedRoutes()) { true })
    }

    @Test
    fun aRouteThroughTheStopsOnAnotherRoadIsPlannedAgainOnItBeforeRaisingMargins() {
        // Planned on 300 km, stop 1 km off: 301 km follows the same road, 290 km took another one (Royan, D7).
        assertFalse(TripPreparation.onOtherRoad(300.0, withStop, 301.0))
        assertTrue(TripPreparation.onOtherRoad(300.0, withStop, 290.0))
        assertFalse(TripPreparation.onOtherRoad(null, withStop, 290.0))
        val p = TripPreparation()
        val gen = p.request(key())
        p.routeBuilt(gen, use, reachesAlone = false)
        p.planned(gen, withStop)
        val margins = p.prefs
        assertTrue(p.checked(gen, check(true, 3.0), otherRoute = true))
        assertEquals(margins, p.prefs)
        // Once per request: the next short check raises the margins as before.
        p.planned(gen, withStop)
        assertTrue(p.checked(gen, check(true, 3.0), otherRoute = true))
        assertNotEquals(margins, p.prefs)
        // A check that holds is never planned again, other road or not.
        p.planned(gen, withStop)
        assertFalse(p.checked(gen, check(true, 0.0), otherRoute = true))
        assertTrue(p.state is PrepState.Ready)
    }
}
