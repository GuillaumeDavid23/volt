package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every kind of car over the temperatures, speeds and slopes a driver can meet: no figure out of what cars really
 * use, and each one moves the way the road says.
 */
class ConsumptionSweepTest {
    private class Car(val name: String, val sane: ClosedFloatingPointRange<Double>, val use: Use)

    private fun interface Use {
        /** kWh or litres for [road] at [tempC]. */
        fun of(road: List<RouteSegment>, tempC: Double): Double
    }

    private fun at(tempC: Double, cold: Boolean = false) =
        EnergyEnvironment(measuredOutsideC = tempC, measuredOutsideAtMs = 0, departureMs = 0, cabinCold = cold)

    private val cars = VehicleProfile.ALL.map { p ->
        Car(p.id, 6.0..60.0) { road, t ->
            EnergyConsumptionEstimator(
                p,
                physics = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(p)),
                environment = at(t),
            ).routeKwh(road)
        }
    } + listOf(
        Triple(Powertrain.PETROL, FuelType.SP95_E10, 6.5),
        Triple(Powertrain.PETROL, FuelType.E85, 8.5),
        Triple(Powertrain.PETROL, FuelType.LPG, 8.5),
        Triple(Powertrain.DIESEL, FuelType.DIESEL, 5.5),
        Triple(Powertrain.HYBRID, FuelType.SP95, 5.0),
    ).map { (train, fuel, liters) ->
        val model = FuelModel.forVehicle(GarageEntries.manualFuel("x", "x", train, fuel, liters))!!
        Car("$train $fuel", 2.0..25.0) { road, t -> model.liters(road, at(t)) }
    }

    private fun road(kmh: Double, grade: Double = 0.0, km: Int = 20) = List(km) { RouteSegment(1.0, kmh, grade * 10.0) }

    private fun Car.per100(kmh: Double, tempC: Double, grade: Double = 0.0) = use.of(road(kmh, grade), tempC) * 5

    @Test
    fun everyFlatRoadStaysWithinWhatCarsUse() {
        for (car in cars) {
            for (t in TEMPS) {
                for (v in SPEEDS) {
                    val got = car.per100(v, t)
                    // Slow traffic in extreme weather: the cabin takes most of it, up to twice the usual ceiling.
                    val limit = if (v < 40) car.sane.endInclusive * 2 else car.sane.endInclusive
                    assertTrue("${car.name} $v km/h $t °C: $got", got in car.sane.start..limit)
                }
            }
        }
    }

    @Test
    fun fasterRoadsCostMoreAboveTownSpeeds() {
        for (car in cars) {
            for (t in TEMPS) {
                for ((slow, fast) in listOf(90.0 to 110.0, 110.0 to 130.0, 130.0 to 150.0)) {
                    val a = car.per100(slow, t)
                    val b = car.per100(fast, t)
                    assertTrue("${car.name} $t °C: $a at $slow, $b at $fast", b > a)
                }
            }
        }
    }

    @Test
    fun coldNeverMakesACarFrugalAndHeatCostsTheAirConditioning() {
        for (car in cars) {
            for (v in SPEEDS) {
                val colder = listOf(20.0, 10.0, 0.0, -10.0, -20.0).map { car.per100(v, it) }
                assertTrue("${car.name} $v km/h: $colder", colder.zipWithNext().all { (a, b) -> b >= a - 1e-9 })
                assertTrue("${car.name} $v km/h", car.per100(v, 40.0) > car.per100(v, 24.0))
            }
        }
    }

    @Test
    fun climbsCostAndDescentsNeverGiveBackMoreThanTheyTook() {
        for (car in cars) {
            for (t in TEMPS) {
                for (v in SPEEDS) {
                    for (g in listOf(2.0, 5.0, 8.0)) {
                        val flat = car.per100(v, t)
                        val up = car.per100(v, t, g)
                        val down = car.per100(v, t, -g)
                        val where = "${car.name} $v km/h $t °C $g %: up $up flat $flat down $down"
                        assertTrue(where, up > flat && down <= flat)
                        // A hybrid climbs with its engine well loaded, then stops it on the way down.
                        val least = if (car.name.startsWith("HYBRID")) 0.9 else 1 - 1e-9
                        assertTrue(where, up + down >= 2 * flat * least)
                    }
                }
            }
        }
    }

    /** With an unknown, empty, half or full battery: never more fuel with more charge, never a kilometre lost. */
    @Test
    fun aPlugInHybridUsesLessFuelWithMoreCharge() {
        val e208 = VehicleProfile.PEUGEOT_E208_2020
        val car = GarageEntries.manualPlugIn("p", "p", FuelType.SP95_E10, 10.0, 6.0)
        for (t in TEMPS) {
            for (v in SPEEDS) {
                for (km in listOf(5, 40, 200)) {
                    val estimator = EnergyConsumptionEstimator(
                        e208,
                        physics = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(e208)),
                        environment = at(t),
                    )
                    val planner = TripEnergyPlanner(car, at(t), estimator, 10.0)
                    val outlooks = listOf(null, 10.0, 50.0, 100.0)
                        .map { planner.outlook(road(v, km = km), Sourced.manual(30.0), it) }
                    val liters = outlooks.map { it.fuel?.liters ?: 0.0 }
                    assertTrue("$v km/h $t °C $km km: $liters", liters.zipWithNext().all { (a, b) -> b <= a + 1e-9 })
                    for (o in outlooks) {
                        assertTrue("$o", (o.battery?.arrivalPercent ?: 0.0) >= 0)
                        assertTrue("$o", o.fuel?.rangeKm?.let { it.isFinite() && it >= 0 } ?: true)
                    }
                }
            }
        }
    }

    private companion object {
        val TEMPS = listOf(-20.0, -10.0, 0.0, 10.0, 20.0, 30.0, 45.0)
        val SPEEDS = listOf(15.0, 30.0, 50.0, 70.0, 90.0, 110.0, 130.0, 150.0)
    }
}
