package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelModelTest {
    private val petrol = car(Powertrain.PETROL, FuelType.SP95_E10, 6.5)
    private val diesel = car(Powertrain.DIESEL, FuelType.DIESEL, 5.5)
    private val hybrid = car(Powertrain.HYBRID, FuelType.SP95_E10, 5.0, HybridKind.FULL)

    @Test
    fun `the reference mix gives back the consumption of the vehicle`() {
        for (v in listOf(petrol, diesel, hybrid, car(Powertrain.PETROL, FuelType.E85, 8.5))) {
            val model = model(v)
            val l100 = l100(model, FuelModel.ReferenceMix.SEGMENTS, 12.0, cold = true)
            assertEquals(v.fuel!!.consumptionL100km!!.value, l100, 1e-6)
        }
    }

    /** Steady speeds of 74 cars (ORNL, US DOE fact 772): 31.86, 27.93, 24.12 and 20.49 mpg at 50 to 80 mph. */
    @Test
    fun `motorway speed costs what was measured on real cars`() {
        val steady = object : RoadLoad(1400.0, VehicleEnergyParams.CLASS_CDA, VehicleEnergyParams.CLASS_CRR) {
            override fun kineticJ(segment: RouteSegment, v: Double) = 0.0
        }
        val model = FuelModel(FuelType.SP95, Sourced.manual(6.5), null, EngineFamily.SPARK, steady)
        val at50 = l100(model, road(80.5), 20.0)
        assertEquals(31.86 / 27.93, l100(model, road(96.6), 20.0) / at50, 0.03)
        assertEquals(31.86 / 24.12, l100(model, road(112.7), 20.0) / at50, 0.06)
        assertEquals(31.86 / 20.49, l100(model, road(128.7), 20.0) / at50, 0.12)
    }

    /** fueleconomy.gov: city mileage 10 to 20 % lower at -7 °C than at 25 °C, hybrids 20 to 40 %. */
    @Test
    fun `cold costs what the EPA figures say`() {
        fun loss(v: GarageVehicle, km: Double) =
            1 - l100(model(v), road(30.0, km), 25.0, cold = true) / l100(model(v), road(30.0, km), -7.0, cold = true)
        assertTrue("petrol ${loss(petrol, 12.0)}", loss(petrol, 12.0) in 0.10..0.20)
        assertTrue("petrol, short ${loss(petrol, 5.6)}", loss(petrol, 5.6) in 0.15..0.33)
        assertTrue("hybrid ${loss(hybrid, 12.0)}", loss(hybrid, 12.0) in 0.20..0.40)
    }

    @Test
    fun `scenarios keep the order known on the road`() {
        val town = road(25.0)
        val country = road(70.0)
        val motorway = road(125.0)
        val hills = (0 until 20).map { RouteSegment(1.0, 70.0, if (it % 2 == 0) 50.0 else -50.0) }
        val electric = EnergyConsumptionEstimator(
            VehicleProfile.PEUGEOT_E208_2020,
            physics = PhysicsEnergyModel(EnergyParamsCatalog.PEUGEOT_E208_2020),
            environment = environment(15.0, false),
        )
        val table = StringBuilder()
        fun row(name: String, use: (List<RouteSegment>) -> Double): List<Double> =
            listOf(town, country, motorway, hills).map(use).also { table.append("\n$name $it") }
        val p = row("petrol") { l100(model(petrol), it, 15.0) }
        val d = row("diesel") { l100(model(diesel), it, 15.0) }
        val h = row("hybrid") { l100(model(hybrid), it, 15.0) }
        val e = row("electric") { r -> electric.routeKwh(r) / r.sumOf { it.lengthKm } * 100 }
        println(table)
        // Town, country, motorway, hills.
        for (engine in listOf(p, d)) {
            assertTrue("$table", engine[0] > engine[1] && engine[2] > engine[1] && engine[3] > engine[1])
        }
        assertTrue("a hybrid is at its best in town$table", h[0] < h[2] && h[0] / h[1] < p[0] / p[1])
        assertTrue("$table", e[0] < e[2])
        assertTrue("not the electric model in litres$table", p[0] / p[2] > 1.4 * e[0] / e[2])
    }

    @Test
    fun `a long steady descent burns almost nothing`() {
        val down = List(10) { RouteSegment(1.0, 70.0, -60.0) }
        assertTrue(l100(model(petrol), down, 15.0) < 0.15 * l100(model(petrol), road(70.0), 15.0))
        assertTrue(l100(model(hybrid), down, 15.0) < 0.15 * l100(model(hybrid), road(70.0), 15.0))
    }

    @Test
    fun `heating is free, air conditioning is not`() {
        fun at(v: GarageVehicle, c: Double, on: Boolean) =
            model(v).liters(road(50.0), environment(c, false), TripConditions(c, on))
        assertEquals(at(petrol, 0.0, false), at(petrol, 0.0, true), 1e-9)
        assertTrue(at(petrol, 35.0, true) > 1.03 * at(petrol, 35.0, false))
    }

    @Test
    fun `a hybrid of unknown kind is counted between the two`() {
        fun town(kind: HybridKind) = l100(model(car(Powertrain.HYBRID, FuelType.SP95_E10, 5.0, kind)), road(25.0), 15.0)
        assertTrue(town(HybridKind.UNKNOWN) in town(HybridKind.FULL)..town(HybridKind.MILD))
        val named = car(Powertrain.HYBRID, FuelType.DIESEL, 5.0).copy(variant = "2.0 TDI Mild Hybrid")
        assertEquals(HybridKind.MILD, named.hybridKind())
        assertEquals(HybridKind.UNKNOWN, car(Powertrain.HYBRID, FuelType.SP95, 5.0).hybridKind())
    }

    @Test
    fun `no consumption, no model`() {
        assertNull(FuelModel.forVehicle(GarageEntries.manualFuel("v", "Car", Powertrain.PETROL, FuelType.SP95)))
        assertNull(FuelModel.forVehicle(car(Powertrain.PETROL, FuelType.SP95, 0.6)))
        assertNull(FuelModel.forVehicle(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)))
    }

    @Test
    fun `an official figure is raised to real driving, but never used for a plug-in hybrid`() {
        val spec = FuelSpec(FuelType.DIESEL, consumptionL100km = Sourced(5.0, Provenance.PROVIDER, "ADEME"))
        val real = FuelModel.realAverage(Powertrain.DIESEL, spec)
        assertEquals(5.0 * 1.181, real!!.value, 1e-9)
        assertEquals(Provenance.ESTIMATED, real.provenance)
        assertNull(FuelModel.realAverage(Powertrain.PLUG_IN_HYBRID, spec))
        val typed = spec.copy(consumptionL100km = Sourced.manual(7.0))
        assertNotNull(FuelModel.realAverage(Powertrain.PLUG_IN_HYBRID, typed))
    }

    private fun model(v: GarageVehicle) = FuelModel.forVehicle(v)!!

    private fun l100(m: FuelModel, route: List<RouteSegment>, tempC: Double, cold: Boolean = false) =
        m.liters(route, environment(tempC, cold)) / route.sumOf { it.lengthKm } * 100

    private fun environment(tempC: Double, cold: Boolean) =
        EnergyEnvironment(measuredOutsideC = tempC, measuredOutsideAtMs = 0, departureMs = 0, cabinCold = cold)

    private fun road(kmh: Double, km: Double = 20.0) = listOf(RouteSegment(km, kmh))

    private fun car(p: Powertrain, fuel: FuelType, l100: Double, kind: HybridKind? = null) =
        GarageEntries.manualFuel("v", "Car", p, fuel, l100).let { it.copy(fuel = it.fuel!!.copy(hybrid = kind)) }
}
