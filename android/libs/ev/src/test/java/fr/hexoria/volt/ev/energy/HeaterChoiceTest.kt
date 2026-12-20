package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The driver's heat-pump answer in the Garage replaces the catalogue's, and only the heating changes. */
class HeaterChoiceTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020

    private fun whKm(params: VehicleEnergyParams, tempC: Double) =
        PhysicsEnergyModel(params).segment(RouteSegment(10.0, 80.0), SegmentConditions(tempC)).totalWh / 10

    @Test
    fun noAnswerKeepsTheCatalogue() {
        assertEquals(EnergyParamsCatalog.PEUGEOT_E208_2020, EnergyParamsCatalog.forProfile(e208))
        assertEquals(HeaterKind.UNKNOWN, EnergyParamsCatalog.forProfile(e208, null, null).heater)
    }

    @Test
    fun theAnswerReplacesOnlyTheHeater() {
        val resistive = EnergyParamsCatalog.forProfile(e208, null, HeaterKind.RESISTIVE)
        assertEquals(EnergyParamsCatalog.PEUGEOT_E208_2020.copy(heater = HeaterKind.RESISTIVE), resistive)
        assertEquals(HeaterKind.HEAT_PUMP, EnergyParamsCatalog.forProfile(e208, null, HeaterKind.HEAT_PUMP).heater)
    }

    @Test
    fun withoutAHeatPumpTheColdCostsMoreAndMildWeatherNothing() {
        val unknown = EnergyParamsCatalog.forProfile(e208)
        val resistive = EnergyParamsCatalog.forProfile(e208, null, HeaterKind.RESISTIVE)
        val pump = EnergyParamsCatalog.forProfile(e208, null, HeaterKind.HEAT_PUMP)
        assertTrue(whKm(resistive, 2.0) > whKm(unknown, 2.0))
        assertTrue(whKm(unknown, 2.0) > whKm(pump, 2.0))
        assertEquals(whKm(unknown, 22.0), whKm(resistive, 22.0), 1e-9)
    }
}
