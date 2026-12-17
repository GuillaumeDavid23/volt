package fr.hexoria.volt.ev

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
            PlannerPreferences(preferredNetworks = setOf("Ionity")),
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
}
