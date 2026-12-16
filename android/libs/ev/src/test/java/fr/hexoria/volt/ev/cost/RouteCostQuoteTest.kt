package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.toll.TollEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteCostQuoteTest {
    @Test
    fun indicativePricesFillOnlyWhatTheDriverLeftEmpty() {
        val own = EnergyTariffs(homeEurPerKwh = Sourced.manual(0.15))
        val filled = TariffDefaults.filled(own)
        assertEquals(Provenance.MANUAL, filled.homeEurPerKwh?.provenance)
        assertEquals(Provenance.ESTIMATED, filled.publicDcEurPerKwh?.provenance)
        assertTrue(filled.publicDcEurPerKwh?.source.orEmpty().isNotEmpty())
        assertNull("No made-up pump price", filled.fuelEurPerLiter)
    }

    @Test
    fun homeTripWithoutTollIsPricedAtTheHomePriceAndSaysItIsAnEstimate() {
        val cost = RouteCostQuote.electric(10.0, null, emptyList(), TariffDefaults.filled(EnergyTariffs()), facts(0.0))
        val energy = cost.energy as Money.Known
        assertEquals(2.001, energy.eur, 1e-9)
        assertEquals(Provenance.ESTIMATED, energy.provenance)
        assertEquals(TollEstimate.NoToll, cost.toll)
        assertTrue(cost.total is Money.Known)
    }

    @Test
    fun tolledRouteKeepsAnUnknownTollAndAnUnknownTotal() {
        val cost = RouteCostQuote.electric(
            10.0,
            30.0,
            emptyList(),
            TariffDefaults.filled(EnergyTariffs()),
            facts(85.0),
        )
        assertTrue(cost.toll is TollEstimate.Unknown)
        assertTrue(cost.energy is Money.Known)
        assertTrue("Never a total without the toll", cost.total is Money.Unknown)
    }

    @Test
    fun mapWithoutTollInformationIsNotAFreeRoad() {
        assertTrue(RouteCostQuote.toll(null) is TollEstimate.Unknown)
        assertEquals(TollEstimate.NoToll, RouteCostQuote.toll(0.1))
    }

    @Test
    fun plannedStopEnergyIsPricedAtThePublicPrice() {
        val stop = ChargeStopEnergy(storedKwh = 30.0, durationMin = 25.0, kind = ChargerKind.DC)
        val cost = RouteCostQuote.electric(
            40.0,
            20.0,
            listOf(stop),
            TariffDefaults.filled(EnergyTariffs()),
            facts(0.0),
        )
        val energy = cost.energy as Money.Known
        // 20 kWh from home at 0.2001, then 20 of the 30 stored kWh bought at 0.60 per delivered kWh.
        assertEquals(20 * 0.2001 + 20 * 0.60 / ChargeStopEnergy.DC_EFFICIENCY, energy.eur, 1e-9)
        assertEquals(1, cost.chargingStops)
        assertEquals(1500.0, cost.chargingTimeS, 0.0)
    }

    @Test
    fun fuelCostNeedsBothConsumptionAndPrice() {
        val noPrice = RouteCostQuote.fuel(facts(0.0), Sourced.manual(6.0), EnergyTariffs())
        assertTrue(noPrice?.energy is Money.Unknown)
        assertNull(RouteCostQuote.fuel(facts(0.0), null, EnergyTariffs()))
        val priced = RouteCostQuote.fuel(
            facts(0.0),
            Sourced.manual(6.0),
            EnergyTariffs(fuelEurPerLiter = Sourced.manual(1.8)),
        )
        assertEquals(10.8, (priced?.energy as Money.Known).eur, 1e-9)
    }

    private fun facts(tolledKm: Double?) = RouteFacts(100.0, 3600.0, tolledKm)

    @Test
    fun anUntouchedIndicativePriceStaysADefaultAndATypedOneIsTheDrivers() {
        assertNull(TariffDefaults.typed(null, TariffDefaults.HOME, 0.2001, 0L))
        assertEquals(Provenance.MANUAL, TariffDefaults.typed(null, TariffDefaults.HOME, 0.18, 5L)?.provenance)
        assertNull("Emptied = unknown", TariffDefaults.typed(Sourced.manual(0.18), Sourced.manual(0.18), null, 0L))
        val own = Sourced.manual(0.18)
        assertEquals(own, TariffDefaults.typed(own, own, 0.18, 0L))
    }
}
