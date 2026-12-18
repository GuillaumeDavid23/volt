package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.toll.TollEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripCostEngineTest {
    private val tariffs = EnergyTariffs(
        homeEurPerKwh = Sourced.manual(0.20),
        publicAcEurPerKwh = Sourced.manual(0.35),
        publicDcEurPerKwh = Sourced.manual(0.50),
        fuelEurPerLiter = Sourced.manual(1.80),
    )

    private fun eur(m: Money) = (m as Money.Known).eur

    @Test
    fun shortTripOnlyUsesHomeEnergy() {
        val cost = TripCostEngine.electric(startKwh = 40.0, consumedKwh = 10.0, stops = emptyList(), tariffs = tariffs)
        assertEquals(2.0, eur(cost.energyUsed), 1e-9)
        assertEquals(0.0, eur(cost.paidOnTheWay), 1e-9)
        assertEquals(30.0, cost.arrivalKwh, 1e-9)
        assertEquals(0.0, cost.keptKwh, 1e-9)
    }

    /** 40 kWh from home, 30 kWh stored at a DC charger (losses paid), 60 kWh used: 10 kWh bought are kept. */
    @Test
    fun boughtEnergyLeftOnArrivalIsPaidButNotCountedAsUsed() {
        val stop = ChargeStopEnergy(storedKwh = 30.0, durationMin = 25.0, kind = ChargerKind.DC, efficiency = 0.9)
        val cost = TripCostEngine.electric(40.0, 60.0, listOf(stop), tariffs)
        val paid = 30.0 / 0.9 * 0.50
        assertEquals(paid, eur(cost.paidOnTheWay), 1e-9)
        assertEquals(10.0, cost.keptKwh, 1e-9)
        assertEquals(paid / 3, eur(cost.keptValue), 1e-9)
        assertEquals(40 * 0.20 + paid * 2 / 3, eur(cost.energyUsed), 1e-9)
        // No double counting: used = departure energy used + paid − kept.
        assertEquals(40 * 0.20 + paid - eur(cost.keptValue), eur(cost.energyUsed), 1e-9)
    }

    @Test
    fun reliableStationTariffWinsOverTheFallback() {
        val tariff = StationTariff(eurPerKwh = 0.39, eurPerMinute = 0.1, sessionFeeEur = 1.0, reliable = true)
        val stop = ChargeStopEnergy(20.0, 30.0, ChargerKind.DC, tariff, efficiency = 1.0)
        assertEquals(20 * 0.39 + 3.0 + 1.0, eur(TripCostEngine.bill(stop, tariffs)), 1e-9)
        val unsure = stop.copy(tariff = tariff.copy(reliable = false))
        assertEquals(20 * 0.50, eur(TripCostEngine.bill(unsure, tariffs)), 1e-9)
    }

    @Test
    fun unknownPricesAreNeverFree() {
        val noHome = EnergyTariffs(publicDcEurPerKwh = Sourced.manual(0.5))
        val cost = TripCostEngine.electric(10.0, 5.0, emptyList(), noHome)
        assertEquals(Money.unknown(EnergyTariffs.HOME_PRICE), cost.energyUsed)

        val stop = ChargeStopEnergy(20.0, 20.0, ChargerKind.AC)
        val noAc = TripCostEngine.electric(10.0, 25.0, listOf(stop), noHome)
        assertTrue(noAc.paidOnTheWay is Money.Unknown)
        assertTrue(noAc.energyUsed is Money.Unknown)
    }

    @Test
    fun energyBeyondTheBatteryHasNoPrice() {
        val cost = TripCostEngine.electric(10.0, 15.0, emptyList(), tariffs)
        assertEquals(Money.unknown(TripCostEngine.MISSING_ENERGY), cost.energyUsed)
        assertEquals(0.0, cost.arrivalKwh, 0.0)
    }

    @Test
    fun offPeakBlendAndWeakestProvenance() {
        val t = tariffs.copy(homeOffPeakEurPerKwh = Sourced.estimated(0.10), offPeakShare = 0.5)
        val price = t.homeKwhPrice() as Money.Known
        assertEquals(0.15, price.eur, 1e-9)
        assertEquals(Provenance.ESTIMATED, price.provenance)
    }

    @Test
    fun fuelCost() {
        val cost = TripCostEngine.fuel(200.0, Sourced.manual(6.0), tariffs)!!
        assertEquals(12.0, cost.liters, 1e-9)
        assertEquals(21.6, eur(cost.energyUsed), 1e-9)
        assertNull(TripCostEngine.fuel(200.0, null, tariffs))
        assertTrue(TripCostEngine.fuel(200.0, Sourced.manual(6.0), EnergyTariffs())!!.energyUsed is Money.Unknown)
    }

    @Test
    fun tradeOffSaysMinutesSavedForExtraEuros() {
        val noToll =
            RouteCost(totalTimeS = 4 * 3600.0, energy = Money.of(20.0, Provenance.MANUAL), toll = TollEstimate.NoToll)
        val toll = RouteCost(
            totalTimeS = 4 * 3600.0 - 33 * 60,
            energy = Money.of(18.4, Provenance.MANUAL),
            toll = TollEstimate.Priced(21.2, listOf("APRR 2026")),
        )
        val t = TradeOff.between(toll, noToll)
        assertEquals(33, t.minutesSaved)
        assertEquals(19.6, t.extraEur!!, 1e-9)
        assertTrue(t.timeMatters && t.costMatters)
    }

    @Test
    fun tradeOffHasNoPriceWhenATollIsUnknown() {
        val a = RouteCost(3600.0, Money.of(5.0, Provenance.MANUAL), TollEstimate.Unknown("x"))
        val b = RouteCost(3700.0, Money.of(5.0, Provenance.MANUAL), TollEstimate.NoToll)
        val t = TradeOff.between(a, b)
        assertNull(t.extraEur)
        assertTrue(!t.timeMatters)
    }
}
