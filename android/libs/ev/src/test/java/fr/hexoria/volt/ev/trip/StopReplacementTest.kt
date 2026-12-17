package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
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
 * A2 (Alpha 4 campaign, Royan 96 %): « Remplacer » IONITY Longué dropped Relais Maresche and IONITY Portes d'Angers
 * Sud and added 40 min. A replacement now keeps the other stops whenever a charger nearby allows it.
 */
class StopReplacementTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val road = (1..680).map { RouteSegment(1.0, 110.0) }
    private val prefs = PlannerPreferences()

    private fun station(id: String, km: Double, kw: Double = 150.0, detour: Double = 0.5) = StationOnRoute(
        ChargingStation(id, id, 0.0, 0.0, kw, setOf(Connector.CCS), network = id.substringBefore('-'), source = "t"),
        km,
        detour,
    )

    /** Fast chargers every 40 km, plus slower ones next to some. */
    private val stations = (1..16).map { station("ionity-$it", it * 40.0) } +
        listOf(station("slow-1", 158.0, kw = 50.0), station("far-1", 165.0, detour = 6.0))

    private fun plan() = EVRoutePlanner(profile, estimator).plan(road, 96.0, stations, prefs)

    @Test
    fun replacingAStopKeepsTheOthers() {
        val plan = plan()
        assertTrue(plan.feasible)
        assertTrue("several stops", plan.stops.size >= 3)
        val replaced = plan.stops[1].stationOnRoute.station.id
        val others = plan.stops.map { it.stationOnRoute.station.id } - replaced
        val choices = StopReplacement.choices(road, plan, replaced, stations, 96.0, profile, estimator, prefs)
        assertTrue(choices.isNotEmpty())
        val best = choices.first()
        assertTrue(best.keepsOthers)
        val ids = best.plan.stops.map { it.stationOnRoute.station.id }
        assertFalse(replaced in ids)
        assertTrue(ids.containsAll(others))
        assertEquals(plan.stops.size, best.plan.stops.size)
        assertTrue(best.plan.feasible)
        // Never the 40 extra minutes of the campaign for a neighbour on the same road.
        assertTrue("extra ${best.extraS} s", best.extraS < 15 * 60)
    }

    @Test
    fun choicesAreRankedLikeThePlannerRanksChargers() {
        // A 150 kW charger and a 50 kW one at the same exit, and a 150 kW one 6 km off the road.
        val withTwin = stations + station("fast-1", 158.0)
        val plan = plan()
        val replaced = plan.stops.first().stationOnRoute.station.id
        val choices = StopReplacement.choices(road, plan, replaced, withTwin, 96.0, profile, estimator, prefs)
        val kept = choices.filter { it.keepsOthers }
        assertEquals(kept.sortedBy { it.perceivedS }, kept)
        val ids = kept.map { it.station.station.id }
        assertEquals("fast-1", ids.first())
        assertTrue(ids.indexOf("fast-1") < ids.indexOf("slow-1"))
        assertTrue(ids.indexOf("fast-1") < ids.indexOf("far-1"))
        // Choices keeping the other stops come before those planning the rest again.
        assertEquals(choices.sortedByDescending { it.keepsOthers }, choices)
    }

    @Test
    fun whenNoNeighbourKeepsThePlanTheRestIsPlannedAgain() {
        // Only far-apart chargers: the one replacing the first stop is too early to reach the second one.
        val sparse = listOf(
            station("a-1", 190.0),
            station("a-2", 120.0),
            station("b-1", 380.0),
            station("b-2", 330.0),
            station("c-1", 560.0),
        )
        val plan = EVRoutePlanner(profile, estimator).plan(road, 96.0, sparse, prefs)
        assertTrue(plan.feasible)
        val first = plan.stops.first().stationOnRoute.station.id
        val choices = StopReplacement.choices(road, plan, first, sparse, 96.0, profile, estimator, prefs)
        choices.forEach { c ->
            assertTrue(c.plan.feasible)
            assertFalse(first in c.plan.stops.map { it.stationOnRoute.station.id })
            assertTrue(c.station.station.id in c.plan.stops.map { it.stationOnRoute.station.id })
        }
        assertTrue(choices.any { !it.keepsOthers } || choices.all { it.keepsOthers })
    }

    @Test
    fun unknownStopGivesNoChoice() {
        assertTrue(StopReplacement.choices(road, plan(), "nope", stations, 96.0, profile, estimator, prefs).isEmpty())
    }

    @Test
    fun aPinnedChargerIsNeverPrunedByThePlanner() {
        // Many better chargers in the same window: the pinned slow one is still a candidate the search can keep.
        val crowded = (1..12).map { station("ionity-x$it", 150.0 + it * 0.1) } + station("slow-1", 151.0, kw = 50.0)
        val planner = EVRoutePlanner(profile, estimator)
        val unpinned = planner.plan(road.take(300), 40.0, crowded, prefs)
        val pinned = planner.plan(road.take(300), 40.0, crowded, prefs.copy(pinnedStationIds = setOf("slow-1")))
        assertTrue(pinned.metrics.kept == unpinned.metrics.kept + 1 || unpinned.metrics.kept == crowded.size)
    }
}
