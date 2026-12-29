package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TopUpChoice
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.StopPruning
import java.io.File
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Non-regression of the Amiens and Royan scenarios (docs/volt/reviews/ALPHA4_PLANNER.md) with the physics engine,
 * whose spread becomes the arrival margin (one prudence mechanism). SYNTHETIC routes, real IRVE pack for Royan.
 */
class PlanningWithPhysicsTest {
    private val prefs = PlannerPreferences()

    @Test
    fun thePhysicsEngineHasASpreadAndTheLegacyOneDoesNot() {
        val segment = RouteSegment(10.0, 80.0)
        val physics = EnergyFixtures.at(5.0)
        assertTrue(physics.planningSegmentKwh(segment) > physics.segmentKwh(segment) * 1.05)
        val legacy = fr.hexoria.volt.ev.EnergyConsumptionEstimator(E208)
        assertEquals(legacy.segmentKwh(segment), legacy.planningSegmentKwh(segment), 0.0)
        // A default weather widens the margin more than a forecast or a measure.
        val default = EnergyFixtures.physics(env = EnergyEnvironment(departureMs = 0L, cabinCold = false))
        assertTrue(default.planningShare(segment) > physics.planningShare(segment))
    }

    @Test
    fun amiensUselessStopIsStillRemovedWithPhysics() {
        val estimator = EnergyFixtures.at(5.0)
        fun road(km: Int) = (1..km).map { RouteSegment(1.0, 80.0) }

        // Short legs: the usual minimum is above floor + spread, so the planner counts the central energy only.
        fun percent(km: Int) = road(km).sumOf { estimator.segmentKwh(it) } / E208.usableCapacityKwh * 100
        assertEquals(
            prefs.arrivalMinSocPercent,
            prefs.reservePercent(prefs.arrivalMinSocPercent, spread(road(75))),
            0.0,
        )
        val charger = StationOnRoute(
            ChargingStation("amiens-sud", "Amiens Sud", 0.0, 0.0, 100.0, setOf(Connector.CCS), source = "t"),
            40.0,
            0.5,
        )
        val soc = prefs.arrivalMinSocPercent + percent(63) + 0.3
        assertTrue(soc - percent(75) < prefs.arrivalMinSocPercent)
        val plan = EVRoutePlanner(E208, estimator).plan(road(75), soc, listOf(charger), prefs)
        assertEquals(1, plan.stops.size)
        val pruned = StopPruning.prune(road(63), listOf(35.0), plan.stops, soc, E208, estimator, prefs, { false })
        assertTrue(pruned.changed && pruned.kept.isEmpty())
        assertTrue(pruned.check.feasible)
        // A trip taken up keeps the stop the driver saw: 0 minutes there would lose the arrival announced.
        val spared = pruned.sparing(plan.stops)
        assertFalse(spared.changed)
        val stops = spared.onRouteOf(plan.stops)
        val check = PlanCheck.run(road(63), listOf(35.0), stops, soc, E208, estimator, prefs)
        assertEquals(TopUpChoice.SAFETY_POINTS, check.legs.first().chargedPoints, 1e-6)
        assertEquals(pruned.check.arrivalSocPercent + TopUpChoice.SAFETY_POINTS, check.arrivalSocPercent, 1e-6)
        val kept = StopPruning.prune(road(63), listOf(35.0), plan.stops, soc, E208, estimator, prefs, { true })
        assertFalse(kept.changed) // the driver's own stop stays
    }

    /**
     * Taken up after VoltNav was closed: each leg holds without charging, the whole way in one go does not, for the
     * doubt grows with the distance. The stop stayed with 0 minutes, and 26 % on arriving became 16 %.
     */
    @Test
    fun aStopTooDoubtfulToRemoveChargesSomething() {
        val estimator = EnergyFixtures.physics(env = EnergyEnvironment(departureMs = 0L, cabinCold = false))
        val road = (1..162).map { RouteSegment(1.0, 100.0) }
        val stopKm = listOf(53.0)
        fun arrival(from: Int) = prefs.reservePercent(prefs.arrivalMinSocPercent, spread(road.drop(from), estimator))
        assertTrue("the doubt decides", arrival(0) > arrival(53) + 1)
        fun percent(legs: List<RouteSegment>) = legs.sumOf { estimator.segmentKwh(it) } / E208.usableCapacityKwh * 100
        val soc = percent(road.take(53)) + ceil(percent(road.drop(53)) + arrival(53))
        val stop = ChargeStop(
            StationOnRoute(
                ChargingStation("mid", "Mid", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
                53.0,
                0.5,
            ),
            65.0,
            77.0,
            660.0,
        )
        fun check(kept: List<ChargeStop>) = PlanCheck.run(road, stopKm, kept, soc, E208, estimator, prefs)
        assertEquals("nothing needed there", 0.0, check(listOf(stop)).legs.first().chargedPoints, 1e-6)
        val pruned = StopPruning.prune(road, stopKm, listOf(stop), soc, E208, estimator, prefs, { false })
        assertFalse(pruned.changed)
        val after = check(pruned.onRouteOf(listOf(stop)))
        assertEquals(TopUpChoice.SAFETY_POINTS, after.legs.first().chargedPoints, 1e-6)
        assertTrue(after.chargeTimeS > 0)
        // Where the driver stops for a reason of their own, nothing is added.
        val own = StopPruning.prune(road, stopKm, listOf(stop), soc, E208, estimator, prefs, { true })
        assertEquals(0.0, check(own.kept).legs.first().chargedPoints, 1e-6)
    }

    private fun spread(
        road: List<RouteSegment>,
        estimator: EnergyConsumptionEstimator = EnergyFixtures.at(5.0),
    ): Double = road.sumOf { estimator.planningMarginKwh(it) } / E208.usableCapacityKwh * 100

    private val royan = listOf(
        Triple(50.250, 2.040, 0.0),
        Triple(50.105, 1.853, 80.0),
        Triple(49.443, 1.099, 118.0),
        Triple(48.432, 0.092, 118.0),
        Triple(47.996, 0.199, 118.0),
        Triple(47.394, 0.684, 118.0),
        Triple(46.580, 0.340, 118.0),
        Triple(46.323, -0.465, 118.0),
        Triple(45.746, -0.633, 118.0),
        Triple(45.624, -1.029, 95.0),
    )

    private fun royanCorridor(): RouteCorridor {
        val straight = royan.zipWithNext().sumOf { (a, b) -> Geo.distanceKm(a.first, a.second, b.first, b.second) }
        val scale = 681.0 / straight
        var km = 0.0
        var s = 0.0
        return RouteCorridor(
            royan.mapIndexed { i, w ->
                if (i > 0) {
                    val p = royan[i - 1]
                    val legKm = Geo.distanceKm(p.first, p.second, w.first, w.second) * scale
                    km += legKm
                    s += legKm / w.third * 3600
                }
                RoutePoint(w.first, w.second, km * 1000, s)
            },
        )
    }

    @Test
    fun royanStaysFeasibleAndWinterNeedsAtLeastAsManyStops() {
        val pack = File("../../app/src/main/assets/volt/irve_stations.pack").takeIf { it.exists() } ?: return
        val index = GridStationIndex(pack.inputStream().use { IrvePack.readGzip(it) }.stations)
        val corridor = royanCorridor()
        val candidates = corridor.stationsAlong(index)
        val stops = HashMap<Double, Int>()
        for (temp in listOf(18.0, 0.0)) {
            val estimator = EnergyFixtures.at(temp, cabinCold = true)
            val plan = EVRoutePlanner(E208, estimator).plan(corridor.segments, 96.0, candidates)
            assertTrue("$temp °C: $plan", plan.feasible)
            val km = plan.stops.map { it.stationOnRoute.routeKm }
            val check = PlanCheck.run(corridor.segments, km, plan.stops, 96.0, E208, estimator)
            assertTrue(check.feasible)
            assertTrue(check.legs.filter { it.stop != null }.all { it.chargesUsefully })
            stops[temp] = plan.stops.size
        }
        assertTrue("$stops", stops.getValue(0.0) >= stops.getValue(18.0))
    }
}
