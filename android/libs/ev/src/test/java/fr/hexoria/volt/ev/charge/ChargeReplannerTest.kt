package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeReplannerTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val replanner = ChargeReplanner(EVRoutePlanner(profile, EnergyConsumptionEstimator(profile)))

    // 400 km of motorway: the e-208 needs charging on it.
    private val route = (1..400).map { RouteSegment(1.0, 110.0) }

    private fun station(id: String, km: Double, lat: Double = 0.0, lon: Double = 0.0) =
        StationOnRoute(ChargingStation(id, id, lat, lon, 100.0, setOf(Connector.CCS), source = "test"), km, 1.0)

    private val first = station("first", 120.0)
    private val second = station("second", 240.0)
    private val third = station("third", 330.0)
    private val near = station("near", 160.0)
    private val all = listOf(first, near, second, third, station("other", 280.0))

    private fun ids(stops: List<StationOnRoute>) = stops.map { it.station.id }

    @Test
    fun remainingRouteStartsWhereTheCarIs() {
        val rest = ChargeReplanner.remaining(listOf(RouteSegment(10.0, 90.0, 100.0), RouteSegment(5.0, 50.0)), 6.0)
        assertEquals(2, rest.size)
        assertEquals(4.0, rest[0].lengthKm, 1e-9)
        assertEquals(40.0, rest[0].elevationDeltaM, 1e-9)
        assertEquals(9.0, rest.sumOf { it.lengthKm }, 1e-9)
        assertEquals(15.0, ChargeReplanner.remaining(listOf(RouteSegment(15.0, 90.0)), 0.0).single().lengthKm, 0.0)
    }

    @Test
    fun chargedAsPlannedKeepsTheNextStops() {
        // At the first stop, charged to 80 %: the later stop is still needed.
        val r = replanner.replan(route, 120.0, 80.0, all, listOf(second))
        assertTrue("$r", r is Replan.OnTrack)
        r as Replan.OnTrack
        assertEquals(listOf("second"), r.stops.map { it.stationOnRoute.station.id })
        // Positions stay in the route's own km, not from the car.
        assertEquals(240.0, r.stops.first().stationOnRoute.routeKm, 1e-9)
        assertTrue(r.arrivalSocPercent >= 15.0)
    }

    @Test
    fun chargedMoreThanPlannedSkipsAStop() {
        // At 90 km/h, 100 % covers the last 200 km: both planned stops become useless.
        val calm = (1..400).map { RouteSegment(1.0, 90.0) }
        val r = replanner.replan(calm, 200.0, 100.0, all, listOf(second, third))
        assertTrue("$r", r is Replan.FewerStops)
        r as Replan.FewerStops
        assertTrue(r.kept.isEmpty())
        assertEquals(listOf("second", "third"), ids(r.skipped))
        assertTrue(r.arrivalSocPercent >= 15.0)
    }

    @Test
    fun chargedLessThanPlannedProposesStationsOnTheSameRoute() {
        // Only 30 % on leaving: the planned stop at km 240 is out of reach, the one 40 km ahead is not.
        val r = replanner.replan(route, 120.0, 30.0, all, listOf(second, third))
        assertTrue("$r", r is Replan.NewStops)
        r as Replan.NewStops
        assertTrue(r.plan.feasible)
        assertEquals("near", r.plan.stops.first().stationOnRoute.station.id)
        assertEquals(160.0, r.plan.stops.first().stationOnRoute.routeKm, 1e-9)
        assertTrue(r.arrivalSocPercent!! >= 15.0)
        // Planned stops the new plan no longer uses are the ones to take off the route.
        val used = r.plan.stops.map { it.stationOnRoute.station.id }
        assertTrue(r.replaced.none { it.station.id in used })
    }

    @Test
    fun noStationInReachIsInfeasible() {
        val r = replanner.replan(route, 120.0, 12.0, listOf(third), listOf(third))
        assertTrue("$r", r is Replan.Infeasible)
        assertEquals(null, r.arrivalSocPercent)
    }

    @Test
    fun theStationBeingLeftIsNeverANextStop() {
        // The car is at "first" (km 120): even if the route still lists it, it is not proposed again.
        val r = replanner.replan(route, 119.5, 80.0, all, listOf(first, second, third))
        val stops = when (r) {
            is Replan.OnTrack -> r.stops.map { it.stationOnRoute }
            is Replan.FewerStops -> r.kept.map { it.stationOnRoute }
            else -> emptyList()
        }
        assertTrue("$r", "first" !in ids(stops))
    }

    @Test
    fun enoughBatteryWithoutPlannedStopsIsOnTrack() {
        val r = replanner.replan(route, 330.0, 60.0, all, emptyList())
        assertTrue("$r", r is Replan.OnTrack)
        assertTrue((r as Replan.OnTrack).stops.isEmpty())
    }

    /**
     * Emulator, 28/12: 12 % on arriving for 15 wanted, a charger just before that nobody stops at for 3 points. Without
     * a planned stop, « VoltNav suggests: . » and a button that did nothing.
     */
    @Test
    fun aLowArrivalWithoutANewStopSaysSoInsteadOfProposingNothing() {
        val late = station("late", 395.0)
        val levels = (20..60).map { it.toDouble() }
        fun at(soc: Double, planned: List<StationOnRoute>) = replanner.replan(
            ChargeReplanner.Trip(route, 330.0, soc, listOf(late), planned, emptySet(), usual, usual),
        )
        for (planned in listOf(emptyList(), listOf(late))) {
            val results = levels.map { at(it, planned) }
            results.filterIsInstance<Replan.NewStops>().forEach { r ->
                val ids = ids(r.plan.stops.map { it.stationOnRoute })
                assertTrue("$r", ids.any { id -> planned.none { it.station.id == id } })
            }
            val low = results.filter { it.underReservePercent != null }
            assertTrue("the case exists, ${planned.size} planned", low.isNotEmpty())
            low.forEach {
                assertTrue("$it", if (planned.isEmpty()) it is Replan.OnTrack else it is Replan.FewerStops)
                assertTrue("$it", it.arrivalSocPercent!! < usual.arrivalMinSocPercent)
            }
            assertTrue(results.last().underReservePercent == null)
        }
    }

    @Test
    fun routeStopsAreMatchedToStationsByPlace() {
        val a = station("a", 10.0, 49.90, 2.30)
        val b = station("b", 20.0, 50.00, 2.40)
        // One stop on "b" (a few metres off), one stop far from any station.
        val stops = listOf(ChargeReplanner.RouteStop(50.0005, 2.4005), ChargeReplanner.RouteStop(48.0, 2.0))
        val found = ChargeReplanner.matching(listOf(a, b), stops)
        assertEquals(listOf("b"), ids(found))
        assertTrue(ChargeReplanner.isAt(50.0005, 2.4005, b))
        assertTrue(!ChargeReplanner.isAt(48.0, 2.0, b))
    }

    private fun trip(soc: Double, stations: List<StationOnRoute>, excluded: Set<String> = emptySet()) =
        ChargeReplanner.Trip(route, 120.0, soc, stations, listOf(second), excluded, usual, usual)

    private val usual = PlannerPreferences()

    private fun newStops(r: Replan): List<String> {
        assertTrue("$r", r is Replan.NewStops)
        return ids((r as Replan.NewStops).plan.stops.map { it.stationOnRoute })
    }

    @Test
    fun aChargerTheDriverTookOffIsNotProposedAfterTheCharge() {
        val other = station("near2", 165.0)
        val r = replanner.replan(trip(30.0, all + other, excluded = setOf("near")))
        assertEquals("near2", newStops(r).first())
    }

    @Test
    fun aChargerWithoutAWayOrOutOfServiceIsNotProposed() {
        val other = station("near2", 165.0)
        val lost = near.copy(access = AccessCheck.UNREACHABLE)
        assertEquals("near2", newStops(replanner.replan(trip(30.0, all - near + lost + other))).first())
        val broken = near.copy(station = near.station.copy(availability = Availability.OUT_OF_SERVICE))
        assertEquals("near2", newStops(replanner.replan(trip(30.0, all - near + broken + other))).first())
        // Even as the only way out: better to charge more here.
        assertTrue(replanner.replan(trip(30.0, all - near + lost)) is Replan.Infeasible)
        assertTrue(replanner.replan(trip(30.0, all - near + broken)) is Replan.Infeasible)
    }

    @Test
    fun aChargerTakenOffComesBackRatherThanAnImpossibleTrip() {
        assertEquals("near", newStops(replanner.replan(trip(30.0, all, excluded = setOf("near")))).first())
    }

    @Test
    fun theLevelWantedAtTheDestinationCountsAfterTheCharge() {
        val end = trip(65.0, all).copy(travelledKm = 330.0, planned = emptyList())
        val near = station("late", 370.0)
        val wished = end.copy(stations = all + near, prefs = usual.copy(arrivalMinSocPercent = 60.0))
        assertTrue("without the wish", replanner.replan(wished.copy(prefs = usual)) is Replan.OnTrack)
        assertEquals(listOf("late"), newStops(replanner.replan(wished)))
        // Out of reach, the wish gives way: the trip itself is possible.
        val alone = end.copy(stations = emptyList(), prefs = usual.copy(arrivalMinSocPercent = 60.0))
        assertTrue(replanner.replan(alone) is Replan.OnTrack)
    }

    @Test
    fun aStopSharedByTwoOperatorsIsTheOnePlanned() {
        val planned = station("planned", 20.0, 50.0, 2.4)
        val closer = station("closer", 20.0, 50.0002, 2.4002)
        val both = listOf(closer, planned)
        fun at(id: String?) =
            ids(ChargeReplanner.matching(both, listOf(ChargeReplanner.RouteStop(50.0002, 2.4002, id))))
        assertEquals(listOf("planned"), at("planned"))
        assertEquals("unknown: the nearest", listOf("closer"), at("gone"))
        assertEquals(listOf("closer"), at(null))
    }

    /** 60 km left, a planned charger 10 km ahead: 45 % is plenty for the way out alone. */
    private fun shortEnd(soc: Double, back: Double?) =
        ChargeReplanner.Trip(route, 340.0, soc, all + last, listOf(last), emptySet(), usual, usual, back)

    private val last = station("last", 350.0)

    @Test
    fun aStopTheWayBackDependsOnIsKept() {
        val alone = replanner.replan(shortEnd(60.0, null))
        assertTrue("$alone", alone is Replan.FewerStops)
        val left = alone.arrivalSocPercent!!
        assertTrue("enough for both ways", replanner.replan(shortEnd(60.0, left - 1)) is Replan.FewerStops)
        for (need in listOf(left + 2, left + 15, 95.0)) {
            val r = replanner.replan(shortEnd(60.0, need))
            assertTrue("$need: $r", r is Replan.OnTrack)
            r as Replan.OnTrack
            assertTrue(r.forWayBack)
            assertEquals(listOf("last"), ids(r.stops.map { it.stationOnRoute }))
            assertTrue("$need: $r", r.arrivalSocPercent >= minOf(need, 50.0) - 0.5)
        }
    }

    @Test
    fun aRouteKeptIsCountedFromTheNewLevel() {
        val trip = shortEnd(60.0, null)
        val kept = ChargeReplanner.kept(trip, profile, EnergyConsumptionEstimator(profile))
        val stop = kept.stops.single()
        assertEquals("last", stop.stationOnRoute.station.id)
        assertEquals(350.0, stop.stationOnRoute.routeKm, 1e-9)
        assertTrue("$stop", stop.arrivalSocPercent in 45.0..59.0)
        assertTrue(kept.arrivalSocPercent < stop.departureSocPercent)
        val low = ChargeReplanner.kept(trip.copy(socPercent = 25.0), profile, EnergyConsumptionEstimator(profile))
        assertTrue("$low", low.stops.single().run { arrivalSocPercent < 25.0 && departureSocPercent > 25.0 })
    }
}
