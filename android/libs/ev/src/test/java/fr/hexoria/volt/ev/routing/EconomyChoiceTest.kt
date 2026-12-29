package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import org.junit.Assert.assertEquals
import org.junit.Test

class EconomyChoiceTest {
    private val fast = EconomyCandidate(7200.0, 200.0, 14.0, eur(24.0), 1.0, 0.0)
    private val calm = fast.copy(timeS = 7700.0, energy = 12.0, cost = eur(20.5))

    @Test
    fun `the cheaper calm route wins`() = assertEquals(1, EconomyChoice.pick(listOf(fast, calm), 0))

    @Test
    fun `an undefined saving cannot change the route`() {
        val unknown = Money.unknown("price")
        val shown = fast.copy(cost = unknown)
        val other = calm.copy(cost = unknown)
        for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals(0, EconomyChoice.pick(listOf(shown.copy(energy = invalid), other), 0))
            assertEquals(0, EconomyChoice.pick(listOf(shown, other.copy(energy = invalid)), 0))
            assertEquals(2, EconomyChoice.pick(listOf(shown, other.copy(energy = invalid), other), 0))
        }
        assertEquals(0, EconomyChoice.pick(listOf(shown.copy(energy = 0.0), other.copy(energy = 0.0)), 0))
    }

    @Test
    fun `natural routing comes first`() {
        fun kept(c: EconomyCandidate) = assertEquals("$c", 0, EconomyChoice.pick(listOf(fast, c), 0))
        kept(calm.copy(timeS = 7200 * 1.11))
        kept(calm.copy(distanceKm = 251.0))
        kept(calm.copy(minorKm = 1.6))
        kept(calm.copy(minorKm = null))
        kept(calm.copy(uTurns = 1))
        kept(calm.copy(tolledKm = 30.0))
        kept(calm.copy(tolledKm = null))
        val long = fast.copy(timeS = 18_000.0)
        assertEquals("15 min at most", 0, EconomyChoice.pick(listOf(long, calm.copy(timeS = 18_960.0)), 0))
    }

    @Test
    fun `a few cents are not worth another route`() {
        assertEquals(0, EconomyChoice.pick(listOf(fast, calm.copy(energy = 13.5, cost = eur(23.1))), 0))
        val short = EconomyCandidate(900.0, 10.0, 0.8, eur(1.36), 0.3, 0.0)
        val shortCheaper = short.copy(energy = 0.7, cost = eur(1.19))
        assertEquals(0, EconomyChoice.pick(listOf(short, shortCheaper), 0))
    }

    @Test
    fun `without a price the energy decides`() {
        val unknown = Money.unknown("fuel price")
        assertEquals(1, EconomyChoice.pick(listOf(fast.copy(cost = unknown), calm.copy(cost = unknown)), 0))
    }

    @Test
    fun `calmer driving on the same length is found by the fuel model`() {
        val car = GarageEntries.manualFuel("v", "Car", Powertrain.PETROL, FuelType.SP95, 6.5)
        val environment = EnergyEnvironment(measuredOutsideC = 15.0, measuredOutsideAtMs = 0, departureMs = 0)
        fun of(kmh: Double) = EconomyCandidate(
            timeS = 150 / kmh * 3600,
            distanceKm = 150.0,
            energy = FuelModel.forVehicle(car)!!.liters(listOf(RouteSegment(150.0, kmh)), environment),
            cost = Money.unknown("fuel price"),
            minorKm = 0.0,
            tolledKm = 0.0,
        )
        assertEquals(1, EconomyChoice.pick(listOf(of(130.0), of(119.0)), 0))
        assertEquals("too slow", 0, EconomyChoice.pick(listOf(of(130.0), of(110.0)), 0))
    }

    private fun eur(v: Double) = Money.of(v, Provenance.ESTIMATED)
}
