package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The same invented road (60 km: villages, main road, motorway) driven by the four kinds of car VoltNav is given to:
 * electric without an adapter, electric whose adapter drops out, plug-in hybrid, petrol. What each is told at the
 * start, on the way and at the end agrees, and says where it comes from.
 */
class FourProfilesTripTest {
    private val road = List(60) { km -> RouteSegment(1.0, SPEEDS[km * SPEEDS.size / 60]) }
    private val mild = EnergyEnvironment(measuredOutsideC = 15.0, measuredOutsideAtMs = 0, departureMs = 0)
    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(
        e208,
        physics = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020),
        environment = mild,
    )
    private var now = 70_000_000L

    private class Adapter : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(b: BatteryState) = publish(ConnectionState.CONNECTED, b)

        fun drop() = publish(ConnectionState.DISCONNECTED, lastBattery)
    }

    private val adapter = Adapter()
    private val typed = ManualVehicleDataProvider { now }

    private fun estimate(profile: VehicleProfile = e208) = SocEstimator(
        { km, kmh -> estimator.segmentKwh(RouteSegment(km, kmh)) },
        { profile.usableCapacityKwh },
        { now },
        limits = { SocEstimator.Limits.of(profile) },
    )

    private fun hub(estimate: SocEstimator) =
        PriorityVehicleDataProvider(listOf(adapter, typed, estimate)) { now }.also { hub ->
            hub.addListener { _, b -> b?.let(estimate::anchor) }
            hub.start()
        }

    /** Drives [part] of the road, one fix a second; [eachKm] sees the level left by the electric model. */
    private fun SocEstimator.drive(part: List<RouteSegment>, eachKm: (kwhUsed: Double) -> Unit = {}) {
        var used = 0.0
        onFix(0.0, now)
        for (segment in part) {
            val mps = segment.speedKmh / 3.6
            repeat((1000 / mps).toInt()) {
                now += 1000
                onFix(mps, now)
            }
            used += estimator.segmentKwh(segment)
            eachKm(used)
        }
    }

    private fun percent(kwh: Double) = kwh / e208.usableCapacityKwh * 100

    private fun reading(level: Double) = BatteryState(
        level,
        now,
        DataOrigin.MEASURED,
        source = TelemetrySource.OBD2,
        trust = DataTrust.APPROVED_BY_DRIVER,
    )

    @Test
    fun `electric without an adapter goes from the typed level to the announced arrival`() {
        val estimate = estimate()
        val hub = hub(estimate)
        typed.enter(80.0)
        val announced = TripEnergyPlanner(GarageVehicle.fromProfile(e208), mild, estimator, e208.usableCapacityKwh)
            .outlook(road, batteryPercent = 80.0).battery!!.arrivalPercent!!
        assertEquals(DataOrigin.MANUAL, hub.lastBattery!!.origin)

        estimate.drive(road)
        typed.setDriving(1L)
        now += 1000
        hub.refresh()

        val end = hub.lastBattery!!
        assertEquals("no longer the level typed at the start", DataOrigin.ESTIMATED, end.origin)
        assertEquals(announced, end.socPercent, 1.0)
        assertTrue("its doubt is said", end.uncertaintyPoints!! >= SocEstimator.TYPED_POINTS)
    }

    @Test
    fun `a dropped adapter hands over to an estimate without a jump and takes over again`() {
        val estimate = estimate()
        val hub = hub(estimate)
        adapter.read(reading(80.0))
        estimate.drive(road.take(20)) { used -> adapter.read(reading(80 - percent(used))) }
        val last = hub.lastBattery!!
        assertEquals(DataOrigin.MEASURED, last.origin)

        adapter.drop()
        var before = last.socPercent
        estimate.drive(road.drop(20).take(25)) {
            hub.refresh()
            val level = hub.lastBattery!!
            assertTrue("never up without a charge", level.socPercent <= before + 0.01)
            assertTrue("no jump: $before to ${level.socPercent}", before - level.socPercent < 3.0)
            before = level.socPercent
        }
        val alone = hub.lastBattery!!
        assertEquals("an old reading is never shown as a measure", DataOrigin.ESTIMATED, alone.origin)
        assertEquals(80 - percent(estimator.routeKwh(road.take(45))), alone.socPercent, 1.5)

        adapter.read(reading(alone.socPercent - 2))
        assertEquals("back: the car is right", DataOrigin.MEASURED, hub.lastBattery!!.origin)
        assertEquals(alone.socPercent - 2, hub.lastBattery!!.socPercent, 1e-9)
    }

    @Test
    fun `a low electric car gets there with a charger and is told no without one`() {
        val long = List(3) { road }.flatten()
        val planner = EVRoutePlanner(e208, estimator)
        assertFalse("30 % is not enough", planner.plan(long, 30.0, emptyList()).feasible)
        val station =
            ChargingStation("s", "s", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "test")
        val plan = planner.plan(long, 30.0, listOf(StationOnRoute(station, 40.0, 1.0)))
        assertTrue(plan.feasible)
        assertEquals(1, plan.stops.size)
        assertTrue("${plan.arrivalSocPercent}", plan.arrivalSocPercent >= 10.0)
    }

    @Test
    fun `a plug-in hybrid runs down to its floor then on fuel as announced`() {
        val battery = e208.copy(usableCapacityKwh = 9.0, plugInHybrid = true)
        val car = GarageVehicle(
            id = "h",
            name = "PHEV",
            powertrain = Powertrain.PLUG_IN_HYBRID,
            battery = BatterySpec(Sourced.manual(9.0)),
            fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = Sourced.manual(6.5)),
        )
        val outlook = TripEnergyPlanner(car, mild, estimator, 9.0).outlook(road, Sourced.manual(30.0), 90.0)
        assertFalse(outlook.fuelFree)
        assertTrue("${outlook.fuel}", outlook.fuel!!.liters > 0.5)
        assertEquals(RefuelNeed.NOT_NEEDED, outlook.fuel!!.refuel)

        val estimate = estimate(battery)
        val hub = hub(estimate)
        typed.enter(90.0)
        estimate.drive(road)
        typed.setDriving(1L)
        now += 1000
        hub.refresh()
        assertEquals(TripEnergyOutlook.PLUG_IN_FLOOR_PERCENT, hub.lastBattery!!.socPercent, 0.01)
        assertEquals(outlook.battery!!.arrivalPercent!!, hub.lastBattery!!.socPercent, 3.0)
        assertNull("no electric charging stop is ever planned for it", car.toEnergyProfile())
    }

    @Test
    fun `a petrol car has litres only and never borrows the electric model`() {
        val car = GarageEntries.manualFuel("p", "Petrol", Powertrain.PETROL, FuelType.SP95_E10, 6.0)
        assertNull(car.toEnergyProfile())
        assertNull(car.batteryProfile())
        val full = TripEnergyPlanner(car, mild).outlook(road, Sourced.manual(30.0))
        assertNull(full.battery)
        assertTrue("${full.fuel}", full.fuel!!.liters in 2.5..5.0)
        assertNotNull(full.fuel!!.rangeKm)
        assertEquals(RefuelNeed.NEEDED, TripEnergyPlanner(car, mild).outlook(road, Sourced.manual(4.0)).fuel!!.refuel)
        val unknown = TripEnergyPlanner(car, mild).outlook(road)
        assertEquals(RefuelNeed.UNKNOWN, unknown.fuel!!.refuel)
        assertNull("no range without a level", unknown.fuel!!.rangeKm)
        assertTrue(MissingFigure.FUEL_LEVEL in unknown.missing)
    }

    private companion object {
        val SPEEDS = listOf(45.0, 75.0, 80.0, 60.0, 110.0, 110.0, 80.0, 50.0)
    }
}
