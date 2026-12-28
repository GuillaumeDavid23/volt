package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.RouteAheadSource
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.energy.EnergyFixtures.winterTownTrip
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.trip.PlanCheck
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** VoltVehicle on the physics engine. SYNTHETIC readings and routes. */
class VoltVehiclePhysicsTest {
    private class Fixed(val reading: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, reading)

        override fun stop() = Unit
    }

    private fun obd(soc: Double, soh: Double? = null, outside: Double? = 3.0) = BatteryState(
        soc,
        0L,
        DataOrigin.MEASURED,
        sohPercent = soh,
        outsideTempC = outside,
        source = TelemetrySource.OBD2,
        trust = DataTrust.VALIDATED_ON_VEHICLE,
    )

    private fun typed(soc: Double) =
        BatteryState(soc, 0L, DataOrigin.MANUAL, source = TelemetrySource.MANUAL, trust = DataTrust.TYPED_BY_DRIVER)

    private fun start(reading: BatteryState) {
        VoltVehicle.use(Fixed(reading), E208)
        VoltVehicle.useEnergyModel(EnergyParamsCatalog.forProfile(E208), LearnedConsumption())
        VoltVehicle.setNavigating(false, 0L)
    }

    @After
    fun tearDown() {
        VoltVehicle.useLegacyEnergyModel()
        VoltVehicle.use(null)
    }

    @Test
    fun theArrivalFollowsTheRouteAheadWithItsClimbsAndHeating() {
        start(obd(37.0, soh = 90.56))
        val route = winterTownTrip()
        VoltVehicle.routeAhead = RouteAheadSource { route.segmentsAhead(it) }
        val t = VoltVehicle.snapshot(route.lengthKm, 920.0, false, nowMs = 0L)
        val arrival = t.arrival as ArrivalEstimate.Ok
        // About 7 points by physics since 4.5.3 (WinterTownTripTest), against 3 with the Alpha 3 model.
        assertEquals(30.0, arrival.socPercent, 0.7)
        assertEquals(fr.hexoria.volt.ev.energy.EnergyEngine.VERSION, VoltVehicle.estimator.engineVersion)
        val report = VoltVehicle.energyReport(route.segments, route.hasAltitudes, nowMs = 0L)!!
        assertEquals(SocSource.OBD2, report.socSource)
        assertTrue(report.prediction.contributions.auxWh > 0)
    }

    @Test
    fun aDegradedBatteryLosesMorePointsForTheSameTrip() {
        val route = winterTownTrip()
        start(obd(60.0, soh = 100.0))
        val fresh = VoltVehicle.arrivalSocPercent(route.lengthKm, 920.0, 0L)!!
        start(obd(60.0, soh = 80.0))
        val worn = VoltVehicle.arrivalSocPercent(route.lengthKm, 920.0, 0L)!!
        assertEquals((60 - fresh) / 0.8, 60 - worn, 0.05)
    }

    @Test
    fun withoutObd2ATypedLevelWidensThePrudentArrival() {
        start(typed(23.0))
        val typed = VoltVehicle.arrivalEstimate(15.5, 920.0, false, 0L)
        start(obd(23.0, outside = null))
        val measured = VoltVehicle.arrivalEstimate(15.5, 920.0, false, 0L)
        assertNotNull(typed)
        // Same central figure; only the typed reading is flagged low (prudent under the 15 % reserve).
        assertEquals(measured!!.javaClass, ArrivalEstimate.Ok::class.java)
        assertTrue("$typed", typed is ArrivalEstimate.Low)
    }

    @Test
    fun theArrivalShownInGuidanceIsKeptWithTheEngineFigureBehindIt() {
        start(obd(60.0, outside = null))
        VoltVehicle.arrivalEstimate(40.0, 2400.0, false, 0L)
        assertNull("a preview is not guidance", VoltVehicle.shownArrival)
        VoltVehicle.setNavigating(true, 0L)
        VoltVehicle.arrivalEstimate(40.0, 2400.0, false, 0L)
        val first = VoltVehicle.shownArrival!!
        VoltVehicle.arrivalEstimate(39.0, 2340.0, false, 1_000L)
        val second = VoltVehicle.shownArrival!!
        assertEquals(1_000L, second.atMs)
        assertEquals("steadied on the screen", first.centralPercent, second.centralPercent, 0.0)
        val engine = VoltVehicle.arrivalRange(39.0, 2340.0, 1_000L)!!
        assertEquals("the engine's own figure", engine.centralSocPercent, second.rawCentralPercent, 0.0)
        assertEquals(engine.prudentSocPercent, second.rawPrudentPercent, 0.0)
        VoltVehicle.routeChanged()
        assertNull(VoltVehicle.shownArrival)
        VoltVehicle.setNavigating(false, 0L)
    }

    /** 20/12 emulator: a typed 40 % held while driving made the arrival climb (18 → 26 %, then 18 → 20 %). */
    @Test
    fun aHeldTypedLevelKeepsTheArrivalWhileDriving() {
        start(typed(40.0))
        VoltVehicle.setNavigating(true, 0L)
        val first = VoltVehicle.arrivalSocPercent(40.0, 2400.0, 0L)!!
        // 4 minutes at 90 km/h: 6 km driven, the typed level still shown.
        val later = VoltVehicle.arrivalSocPercent(34.0, 2160.0, 240_000L)!!
        assertEquals(first, later, 0.3)
        VoltVehicle.setNavigating(false, 0L)
    }

    /** The preparation's arrival for [route], as its leg check works it out. */
    private fun prepared(route: RouteCorridor, soc: Double) = PlanCheck.run(
        route.segments,
        emptyList(),
        emptyList(),
        soc,
        VoltVehicle.planningProfile(0L),
        VoltVehicle.planningEstimator(0L),
    ).arrivalSocPercent

    /** 25/12 emulator: « 55 % on arrival » in the preparation, « 56 % » as soon as guidance started. */
    @Test
    fun guidanceStartsFromTheArrivalOfThePreparation() {
        val route = winterTownTrip()
        // With and without the car's own outside temperature.
        for (reading in listOf(typed(56.0), obd(56.0), obd(56.0, outside = null))) {
            start(reading)
            VoltVehicle.routeAhead = RouteAheadSource { route.segmentsAhead(it) }
            val before = prepared(route, 56.0)
            VoltVehicle.setNavigating(true, 0L)
            assertEquals(before, VoltVehicle.arrivalSocPercent(route.lengthKm, 920.0, 0L)!!, 1e-6)
            VoltVehicle.setNavigating(false, 0L)
        }
    }

    private class Moving : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(reading: BatteryState) = publish(ConnectionState.CONNECTED, reading)
    }

    /**
     * Seen on the emulator after a charge: the rest of the trip checked at 18 % on arrival, 12 % in guidance seconds
     * later, as only the guidance counted that the car had used more than planned.
     */
    @Test
    fun aTripPlannedAgainWhileDrivingCountsWhatTheRoadShowed() {
        start(typed(80.0))
        val car = Moving()
        VoltVehicle.use(car, E208)
        VoltVehicle.setNavigating(true, 0L)
        val planned = VoltVehicle.planningEstimator(0L)
        val road = RouteSegment(200.0, 110.0)
        val points = VoltVehicle.capacity(0L).kwhPerPoint
        fun arrival(leftKm: Double, soc: Double, atMs: Long): Double {
            car.read(obd(soc, outside = null).copy(timestampMs = atMs))
            return VoltVehicle.arrivalSocPercent(leftKm, leftKm / 110 * 3600, atMs)!!
        }
        val used = planned.segmentKwh(road.copy(lengthKm = 10.0)) / points * 1.3
        var shown = 0.0
        for (i in 0..8) shown = arrival(200.0 - 10 * i, 90 - used * i, i * 330_000L)
        val now = 8 * 330_000L
        assertTrue("${VoltVehicle.inTripRatio()}", VoltVehicle.inTripRatio() > 1.1)
        val again = VoltVehicle.planningEstimator(now).segmentKwh(road.copy(lengthKm = 120.0)) / points
        assertEquals(shown, 90 - used * 8 - again, 1.5)
        VoltVehicle.setNavigating(false, now)
        assertEquals("a new preparation", 1.0, VoltVehicle.inTripRatio(), 0.0)
    }

    @Test
    fun theCabinWarmUpIsSpentOverTheFirstMinutes() {
        val route = winterTownTrip()
        fun remainingKwh(atMs: Long): Double {
            start(typed(56.0))
            VoltVehicle.routeAhead = RouteAheadSource { route.segmentsAhead(it) }
            VoltVehicle.setNavigating(true, 0L)
            val arrival = VoltVehicle.arrivalSocPercent(route.lengthKm, 920.0, atMs)!!
            VoltVehicle.setNavigating(false, 0L)
            return VoltVehicle.capacity(atMs).kwhPerPoint * (56.0 - arrival)
        }
        val start = remainingKwh(0L)
        val halfway = remainingKwh(5 * 60_000L)
        val warm = remainingKwh(10 * 60_000L)
        assertTrue("$start then $warm", start - warm > 0.2)
        assertEquals((start + warm) / 2, halfway, 1e-6)
        assertEquals("never under the warm car", warm, remainingKwh(20 * 60_000L), 1e-6)
    }
}
