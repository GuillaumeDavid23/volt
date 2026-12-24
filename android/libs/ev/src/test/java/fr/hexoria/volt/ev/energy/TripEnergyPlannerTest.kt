package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEnergyPlannerTest {
    private val route = List(100) { RouteSegment(1.0, 80.0) }
    private val mild = EnergyEnvironment(measuredOutsideC = 15.0, measuredOutsideAtMs = 0, departureMs = 0)
    private val diesel = GarageEntries.manualFuel("d", "Diesel", Powertrain.DIESEL, FuelType.DIESEL, 5.5)
        .copy(tariffs = EnergyTariffs(fuelEurPerLiter = Sourced.manual(1.7)))
    private val e208 = EnergyConsumptionEstimator(
        VehicleProfile.PEUGEOT_E208_2020,
        physics = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020),
        environment = mild,
    )

    @Test
    fun `a diesel has litres and a cost never a battery`() {
        val o = TripEnergyPlanner(diesel, mild).outlook(route, Sourced.manual(40.0))
        assertNull(o.battery)
        val fuel = o.fuel!!
        assertTrue("${fuel.liters}", fuel.liters in 4.0..6.5)
        assertEquals(fuel.liters * 1.7, (o.cost as Money.Known).eur, 1e-9)
        assertEquals(40 - fuel.liters, fuel.arrivalLiters!!, 1e-9)
        assertEquals(RefuelNeed.NOT_NEEDED, fuel.refuel)
        assertTrue("${fuel.rangeKm}", fuel.rangeKm!! in 550.0..750.0)
        assertTrue(o.missing.isEmpty())
    }

    @Test
    fun `an almost empty tank asks for a refuel before the reserve`() {
        val fuel = TripEnergyPlanner(diesel, mild).outlook(route, Sourced.manual(6.0)).fuel!!
        assertEquals(RefuelNeed.NEEDED, fuel.refuel)
        assertTrue("${fuel.refuelWithinKm}", fuel.refuelWithinKm!! in 30.0..70.0)
        val dry = TripEnergyPlanner(diesel, mild).outlook(route, Sourced.manual(2.0)).fuel!!
        assertEquals(0.0, dry.arrivalLiters!!, 1e-9)
        assertEquals(0.0, dry.refuelWithinKm!!, 1e-9)
        assertTrue("${dry.rangeKm}", dry.rangeKm!! in 20.0..50.0)
    }

    @Test
    fun `what is unknown is named not guessed`() {
        val o = TripEnergyPlanner(GarageEntries.manualFuel("p", "Petrol", Powertrain.PETROL, FuelType.SP95), mild)
            .outlook(route)
        assertNull(o.fuel)
        assertEquals(setOf(MissingFigure.CONSUMPTION), o.missing)
        assertTrue(o.cost is Money.Unknown)
        val noLevel = TripEnergyPlanner(diesel.copy(tariffs = EnergyTariffs()), mild).outlook(route)
        assertEquals(setOf(MissingFigure.FUEL_LEVEL, MissingFigure.ENERGY_PRICE), noLevel.missing)
        assertEquals(RefuelNeed.UNKNOWN, noLevel.fuel!!.refuel)
        assertNull(noLevel.fuel!!.rangeKm)
    }

    @Test
    fun `an electric car keeps exactly its own model`() {
        val car = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
        val o = TripEnergyPlanner(car, mild, e208, 46.3).outlook(route, batteryPercent = 80.0)
        assertNull(o.fuel)
        assertEquals(e208.routeKwh(route), o.battery!!.kwh, 1e-9)
        assertEquals(80 - e208.routeKwh(route) / 46.3 * 100, o.battery!!.arrivalPercent!!, 1e-9)
    }

    @Test
    fun `a plug-in hybrid empties its battery first`() {
        val car = GarageVehicle(
            id = "h",
            name = "PHEV",
            powertrain = Powertrain.PLUG_IN_HYBRID,
            battery = BatterySpec(Sourced.manual(10.0)),
            fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = Sourced.manual(6.5)),
        )
        val planner = TripEnergyPlanner(car, mild, e208, 10.0)
        val full = planner.outlook(route, batteryPercent = 100.0)
        val empty = planner.outlook(route, batteryPercent = 10.0)
        val unknown = planner.outlook(route)
        assertTrue("${full.battery}", full.battery!!.arrivalPercent!! in 15.0..18.0)
        assertTrue("${full.fuel} ${empty.fuel}", full.fuel!!.liters < 0.7 * empty.fuel!!.liters)
        assertEquals(0.0, empty.battery!!.kwh, 1e-9)
        assertEquals("unknown level: counted on fuel", empty.fuel!!.liters, unknown.fuel!!.liters, 1e-9)
        assertTrue(MissingFigure.BATTERY_LEVEL in unknown.missing)
    }

    private fun plugIn(consumption: Double? = 6.5) = GarageVehicle(
        id = "h",
        name = "PHEV",
        powertrain = Powertrain.PLUG_IN_HYBRID,
        battery = BatterySpec(Sourced.manual(10.0)),
        fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = consumption?.let { Sourced.manual(it) }),
        tariffs = EnergyTariffs(homeEurPerKwh = Sourced.manual(0.2), fuelEurPerLiter = Sourced.manual(1.8)),
    )

    @Test
    fun `both energies of a plug-in hybrid are paid and its engine keeps its own consumption`() {
        val o = TripEnergyPlanner(plugIn(), mild, e208, 10.0).outlook(route, Sourced.manual(30.0), 100.0)
        val (battery, fuel) = o.battery!! to o.fuel!!
        assertEquals(battery.kwh * 0.2 + fuel.liters * 1.8, (o.cost as Money.Known).eur, 1e-9)
        assertTrue("spread over the whole trip ${fuel.averageL100km}", fuel.averageL100km < 5.0)
        assertTrue("on the engine alone ${fuel.prudentL100km}", fuel.prudentL100km > 5.5)
        assertTrue(!o.fuelFree)
    }

    @Test
    fun `a short trip on the battery needs neither fuel nor its consumption`() {
        val o = TripEnergyPlanner(plugIn(consumption = null), mild, e208, 10.0).outlook(route.take(20), null, 90.0)
        assertTrue(o.fuelFree)
        assertNull(o.fuel)
        assertTrue(MissingFigure.CONSUMPTION !in o.missing)
        assertEquals(o.battery!!.kwh * 0.2, (o.cost as Money.Known).eur, 1e-9)
        val long = TripEnergyPlanner(plugIn(consumption = null), mild, e208, 10.0).outlook(route, null, 90.0)
        assertTrue(MissingFigure.CONSUMPTION in long.missing)
        assertTrue(long.cost is Money.Unknown)
    }
}
