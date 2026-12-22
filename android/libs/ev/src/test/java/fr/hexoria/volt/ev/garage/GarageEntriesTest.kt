package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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
    fun plugInHybridIsNotAFuelOnlyEntry() {
        assertThrows(IllegalArgumentException::class.java) {
            GarageEntries.manualFuel("p", "PHEV", Powertrain.PLUG_IN_HYBRID, FuelType.SP98)
        }
    }
}
