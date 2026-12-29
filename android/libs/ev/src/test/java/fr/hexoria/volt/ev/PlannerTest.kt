package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val planner = EVRoutePlanner(profile, estimator)

    private fun motorway(km: Double) = (1..km.toInt()).map { RouteSegment(1.0, 110.0) }

    private fun station(id: String, km: Double, kw: Double, detour: Double = 1.0, network: String? = null) =
        StationOnRoute(
            ChargingStation(id, id, 0.0, 0.0, kw, setOf(Connector.CCS), network = network, source = "test"),
            km,
            detour,
        )

    @Test
    fun curveInterpolatesAndChargeTimeIsPlausible() {
        assertEquals(76.0, profile.dcCurve.powerKw(30.0), 1e-9)
        // ev-database: 10 -> 80 % in about 28 min on a fast charger.
        val minutes = profile.dcCurve.chargeTimeS(10.0, 80.0, profile.usableCapacityKwh, 150.0) / 60
        assertTrue("10-80 % took $minutes min", minutes in 25.0..40.0)
        // Station power caps the curve.
        assertTrue(
            profile.dcCurve.chargeTimeS(10.0, 50.0, 46.3, 50.0) > profile.dcCurve.chargeTimeS(10.0, 50.0, 46.3, 150.0),
        )
    }

    @Test
    fun estimatorRespondsToSpeedClimbAndCold() {
        val flat90 = estimator.segmentKwh(RouteSegment(100.0, 90.0))
        assertEquals(16.0, flat90, 0.01)
        assertTrue(estimator.segmentKwh(RouteSegment(100.0, 130.0)) > flat90 * 1.3)
        assertTrue(
            estimator.segmentKwh(RouteSegment(10.0, 90.0, 500.0)) > estimator.segmentKwh(RouteSegment(10.0, 90.0)),
        )
        assertTrue(
            estimator.segmentKwh(RouteSegment(10.0, 90.0, -500.0)) < estimator.segmentKwh(RouteSegment(10.0, 90.0)),
        )
        assertTrue(estimator.segmentKwh(RouteSegment(100.0, 90.0), TripConditions(outsideTempC = 0.0)) > flat90)
    }

    @Test
    fun learningMovesTowardsMeasuredAndIgnoresShortTrips() {
        val e = EnergyConsumptionEstimator(profile)
        e.learn(predictedKwh = 10.0, measuredKwh = 12.0, distanceKm = 2.0)
        assertEquals(1.0, e.correctionFactor, 1e-9)
        repeat(30) { e.learn(10.0 * e.correctionFactor, 12.0, 60.0) }
        assertEquals(1.2, e.correctionFactor, 0.01)
    }

    /** 423 French sites declare a fast charge and a Type 2 socket only: the plan counted on CCS there. */
    @Test
    fun aType2OnlySiteIsNeverAFastCharger() {
        val site = station("t2", 100.0, 150.0)
        val type2 = site.copy(station = site.station.copy(connectors = setOf(Connector.TYPE2)))
        assertEquals(profile.maxAcKw, type2.station.powerForKw(profile), 0.0)
        assertFalse(planner.plan(motorway(250.0), 90.0, listOf(type2)).feasible)
        val plan = planner.plan(motorway(250.0), 90.0, listOf(type2, station("ccs", 105.0, 50.0)))
        assertEquals("ccs", plan.stops.first().stationOnRoute.station.id)
        assertEquals(0.0, type2.station.copy(connectors = setOf(Connector.CHADEMO)).powerForKw(profile), 0.0)
    }

    @Test
    fun shortTripNeedsNoStop() {
        val plan = planner.plan(motorway(80.0), 65.0, listOf(station("a", 40.0, 100.0)))
        assertTrue(plan.feasible)
        assertTrue(plan.stops.isEmpty())
        assertTrue(plan.arrivalSocPercent >= 15.0)
    }

    @Test
    fun briefExample350kmFrom65Percent() {
        val stations = listOf(
            station("slow", 100.0, 50.0),
            station("fast1", 120.0, 150.0),
            station("fast2", 220.0, 150.0),
            station("fast3", 290.0, 150.0),
        )
        val plan = planner.plan(motorway(350.0), 65.0, stations)
        assertTrue(plan.feasible)
        assertTrue(plan.stops.isNotEmpty())
        assertTrue(plan.arrivalSocPercent >= 15.0)
        plan.stops.forEach {
            assertTrue(it.arrivalSocPercent >= 10.0)
            assertTrue(it.departureSocPercent <= 90.0)
            assertTrue(it.stationOnRoute.station.maxPowerKw >= 100.0) // fast stations beat the slow one
        }
    }

    @Test
    fun doesNotPickNearestButFastest() {
        // Near 50 kW station vs a 150 kW one a bit further, both reachable.
        val plan = planner.plan(
            motorway(250.0),
            80.0,
            listOf(station("near-slow", 110.0, 50.0), station("far-fast", 140.0, 150.0)),
        )
        assertTrue(plan.feasible)
        assertEquals(listOf("far-fast"), plan.stops.map { it.stationOnRoute.station.id })
    }

    @Test
    fun aLowBatteryStillReachesTheNearestChargerWithAThinMargin() {
        // A charger reached with 8 % left from 20 %: beyond the usual 10 % margin, within the thin one.
        val kwhPerKm = estimator.segmentKwh(RouteSegment(1.0, 110.0), TripConditions())
        val km = floor(0.12 * profile.usableCapacityKwh / kwhPerKm)
        val stations = listOf(station("near", km, 150.0, detour = 0.0), station("next", km + 150.0, 150.0))
        val plan = planner.plan(motorway(km + 280.0), 20.0, stations)
        assertTrue(plan.feasible)
        assertTrue(plan.lowFirstLeg)
        val first = plan.stops.first()
        assertEquals("near", first.stationOnRoute.station.id)
        assertTrue(first.arrivalSocPercent in 6.0..10.0)
        // The usual margin applies again after the first charger.
        plan.stops.drop(1).forEach { assertTrue(it.arrivalSocPercent >= 10.0) }
        // Never used when the usual margin works.
        assertFalse(planner.plan(motorway(km + 280.0), 40.0, stations).lowFirstLeg)
    }

    @Test
    fun noTopUpJustBeforeArriving() {
        // From 22 %, arriving with about 13 %: below the 15 % margin, above the 10 % one at a charger.
        val kwhPerKm = estimator.segmentKwh(RouteSegment(1.0, 110.0), TripConditions())
        val km = floor(0.09 * profile.usableCapacityKwh / kwhPerKm)
        val plan = planner.plan(motorway(km), 22.0, listOf(station("near-end", km - 2, 150.0, detour = 0.0)))
        assertTrue(plan.feasible)
        assertTrue(plan.stops.isEmpty())
        assertTrue(plan.arrivalSocPercent in 10.0..15.0)
        // Well below the margin, the stop stays.
        val low = planner.plan(motorway(km), 18.0, listOf(station("near-end", km - 2, 150.0, detour = 0.0)))
        assertTrue(low.stops.isNotEmpty())
    }

    @Test
    fun infeasibleWhenNoStationInRange() {
        val plan = planner.plan(motorway(400.0), 40.0, listOf(station("too-far", 300.0, 150.0)))
        assertFalse(plan.feasible)
    }

    @Test
    fun skipsOutOfServiceAndIncompatibleStations() {
        val broken = StationOnRoute(
            ChargingStation(
                "broken",
                "b",
                0.0,
                0.0,
                150.0,
                setOf(Connector.CCS),
                source = "t",
                availability = Availability.OUT_OF_SERVICE,
            ),
            120.0,
            1.0,
        )
        val chademo =
            StationOnRoute(
                ChargingStation("chademo", "c", 0.0, 0.0, 150.0, setOf(Connector.CHADEMO), source = "t"),
                125.0,
                1.0,
            )
        val ok = station("ok", 130.0, 100.0)
        val plan = planner.plan(motorway(280.0), 70.0, listOf(broken, chademo, ok))
        assertEquals(listOf("ok"), plan.stops.map { it.stationOnRoute.station.id })
    }

    @Test
    fun preferredNetworkWinsWhenClose() {
        val stations =
            listOf(station("other", 130.0, 150.0, network = "X"), station("mine", 135.0, 150.0, network = "Ionity"))
        val plan = planner.plan(
            motorway(280.0),
            75.0,
            stations,
            PlannerPreferences(choice = ChargeChoicePrefs(preferredNetworks = setOf("IONITY"))),
        )
        assertEquals(listOf("mine"), plan.stops.map { it.stationOnRoute.station.id })
    }

    @Test
    fun batteryStateStaleness() {
        val b = BatteryState(50.0, timestampMs = 0, origin = DataOrigin.MEASURED)
        assertFalse(b.isStale(60_000))
        assertTrue(b.isStale(3 * 60_000))
        assertEquals(23.15, b.availableEnergyKwh(46.3), 1e-9)
    }

    @Test
    fun simulatorIsTaggedSimulated() {
        val sim = SimulatedVehicleDataProvider(socPercent = 50.0, clock = { 0L })
        sim.start()
        sim.tick(3600.0)
        assertEquals(DataOrigin.SIMULATED, sim.lastBattery!!.origin)
        assertEquals(
            50.0 - 15.0 / VehicleProfile.GENERIC_EV.usableCapacityKwh * 100,
            sim.lastBattery!!.socPercent,
            1e-6,
        )
    }

    @Test
    fun everyStopReallyCharges() {
        // Many chargers along the way: none of them may appear as a stop where nothing is charged.
        val stations = (1..30).map { station("s$it", it * 20.0, 150.0, detour = 0.0) }
        val plan = planner.plan(motorway(600.0), 96.0, stations)
        assertTrue(plan.feasible)
        plan.stops.forEach { assertTrue("$it", it.departureSocPercent > it.arrivalSocPercent) }
    }

    @Test
    fun anOutOfReachChargerDoesNotHideALaterOne() {
        // The charger at km 100 is far off the road, the one at km 110 is right on it: only the second is usable.
        val stations = listOf(station("far-off", 100.0, 150.0, detour = 120.0), station("on-road", 110.0, 150.0))
        val plan = planner.plan(motorway(240.0), 60.0, stations)
        assertTrue("$plan", plan.feasible)
        assertEquals(listOf("on-road"), plan.stops.map { it.stationOnRoute.station.id })
    }

    @Test
    fun prefersFewerLongerStopsWhenAlmostAsFast() {
        val stations = (1..40).map { station("s$it", it * 15.0, 100.0) }
        val withPenalty = planner.plan(motorway(650.0), 96.0, stations)
        val without = planner.plan(motorway(650.0), 96.0, stations, PlannerPreferences(extraStopPenaltyS = 0.0))
        assertTrue(withPenalty.feasible && without.feasible)
        assertTrue(withPenalty.stops.size <= without.stops.size)
        // The penalty only steers the choice: it is never counted as time.
        assertEquals(withPenalty.chargeTimeS, withPenalty.stops.sumOf { it.chargeTimeS }, 1e-6)
        assertTrue(withPenalty.totalTimeS - without.totalTimeS < 15 * 60)
    }

    @Test
    fun reportsWhatTheSearchDid() {
        val stations = (1..40).map { station("s$it", it * 15.0, 100.0) } + station("slow", 50.0, 22.0)
        val plan = planner.plan(motorway(650.0), 96.0, stations)
        val m = plan.metrics
        assertEquals(41, m.candidates)
        assertEquals(40, m.usable)
        assertTrue(m.kept in 1..40)
        assertTrue(m.statesExplored > 0 && m.edgesEvaluated > 0)
        assertTrue(m.chargeCurveCalls > 0)
    }

    /** A charger to confirm (open data years old, cut id) only when the confirmed ones do not make the trip. */
    @Test
    fun aChargerToConfirmComesAfterTheConfirmedOnes() {
        val doubtful = station("doubt", 120.0, 150.0).let {
            it.copy(station = it.station.copy(doubts = setOf(ChargerDoubt.NOT_UPDATED)))
        }
        val sure = station("sure", 125.0, 100.0, detour = 3.0)
        val plan = planner.plan(motorway(250.0), 90.0, listOf(doubtful, sure))
        assertTrue(plan.feasible)
        assertEquals(listOf("sure"), plan.stops.map { it.stationOnRoute.station.id })

        val alone = planner.plan(motorway(250.0), 90.0, listOf(doubtful))
        assertEquals(listOf("doubt"), alone.stops.map { it.stationOnRoute.station.id })

        val pinned = PlannerPreferences(pinnedStationIds = setOf("doubt"))
        val chosen = planner.plan(motorway(250.0), 90.0, listOf(doubtful, sure), pinned)
        assertEquals(listOf("doubt"), chosen.stops.map { it.stationOnRoute.station.id })
    }
}
