package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.LearnedFuel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageEntriesTest {
    private val legacy = VehicleProfile.PEUGEOT_E208_2020

    @Test
    fun emptyGarageKeepsTheHistoricalBehaviour() {
        assertSame(legacy, GarageEntries.energyProfile(Garage(), legacy))
    }

    @Test
    fun petrolCarHasNoBatteryFigures() {
        val clio = GarageEntries.manualFuel("c", "Clio", Powertrain.PETROL, FuelType.SP95_E10, 5.8)
        assertNull(GarageEntries.energyProfile(Garage().put(clio), legacy))
    }

    @Test
    fun manualElectricFillsCautiousEstimatesOnly() {
        val car = GarageEntries.manualElectric("m", "Ma voiture", 52.0)
        val b = car.battery!!
        assertEquals(Provenance.MANUAL, b.usableKwh!!.provenance)
        assertEquals(Provenance.ESTIMATED, b.consumptionWhKm!!.provenance)
        assertEquals(Provenance.ESTIMATED, b.maxDcKw!!.provenance)
        val profile = GarageEntries.energyProfile(Garage().put(car), legacy)!!
        assertEquals(52.0, profile.usableCapacityKwh, 0.0)
        assertEquals(GarageEntries.DEFAULT_CONSUMPTION_WH_KM, profile.referenceConsumptionWhKm, 0.0)
    }

    @Test
    fun typedFiguresWin() {
        val car = GarageEntries.manualElectric("m", "Ma voiture", 52.0, consumptionWhKm = 150.0, maxDcKw = 120.0)
        assertEquals(Provenance.MANUAL, car.battery!!.consumptionWhKm!!.provenance)
        assertEquals(150.0, car.toEnergyProfile()!!.referenceConsumptionWhKm, 0.0)
    }

    @Test
    fun aTypedPlugInHybridHasItsBatteryAndItsEngine() {
        val car = GarageEntries.manualPlugIn("p", "PHEV", FuelType.SP95_E10, 10.5, 6.8)
        val battery = car.batteryProfile()!!
        assertEquals(10.5, battery.usableCapacityKwh, 0.0)
        assertTrue(battery.plugInHybrid)
        assertNull("never planned a fast charge", car.toEnergyProfile())
        assertNotNull(FuelModel.forVehicle(car))
        val bare = GarageEntries.manualPlugIn("p", "PHEV", FuelType.SP95_E10)
        assertNull("no capacity is invented", bare.batteryProfile())
        assertNull("no consumption either", FuelModel.forVehicle(bare))
        assertEquals(car, GarageFile.parse(GarageFile.toJson(Garage().put(car))).vehicles.single())
    }

    @Test
    fun anotherFuelMovesOnlyTheCatalogueConsumption() {
        val learned = LearnedFuel(listOf(FuelSample(120.0, 8.0, 7.0)))
        val sheet = Sourced(6.0, Provenance.PROVIDER, "catalogue")
        val car = GarageVehicle(
            "c",
            "Clio",
            Powertrain.PETROL,
            fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = sheet),
        )
            .copy(learnedFuel = learned)
        val sp98 = car.runningOn(FuelType.SP98)
        assertEquals(sheet, sp98.fuel!!.consumptionL100km)
        assertEquals(learned, sp98.learnedFuel)
        val e85 = car.runningOn(FuelType.E85)
        assertEquals("more litres for the same energy", 7.68, e85.fuel!!.consumptionL100km!!.value, 0.01)
        assertEquals(Provenance.ESTIMATED, e85.fuel!!.consumptionL100km!!.provenance)
        assertTrue(e85.learnedFuel.samples.isEmpty())
        val typed = GarageEntries.manualFuel("m", "Clio", Powertrain.PETROL, FuelType.SP95_E10, 9.0)
        assertEquals(typed.fuel!!.consumptionL100km, typed.runningOn(FuelType.E85).fuel!!.consumptionL100km)
        assertSame(car, car.runningOn(FuelType.SP95_E10))
    }

    @Test
    fun plugInHybridIsNotAFuelOnlyEntry() {
        assertThrows(IllegalArgumentException::class.java) {
            GarageEntries.manualFuel("p", "PHEV", Powertrain.PLUG_IN_HYBRID, FuelType.SP98)
        }
    }
}
