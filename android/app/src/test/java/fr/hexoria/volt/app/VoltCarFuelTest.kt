package fr.hexoria.volt.app

import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The fuel row of the car: never a figure nobody gave, and always where the level comes from. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltCarFuelTest {
    private val typed = Sourced.manual(32.0)

    private fun lines(level: Sourced<Double>?, outlook: TripEnergyOutlook?) =
        VoltCarVehicleSource.fuelLines(ApplicationProvider.getApplicationContext(), level, outlook)

    private fun outlook(fuel: FuelUse?, cost: Money, vararg missing: MissingFigure) =
        TripEnergyOutlook(Powertrain.DIESEL, 80.0, null, fuel, cost, missing.toSet())

    private fun use(level: Sourced<Double>?, refuel: RefuelNeed, range: Double? = null, within: Double? = null) =
        FuelUse(FuelType.DIESEL, 4.1, 4.5, 5.2, 5.7, level, level?.let { it.value - 4.1 }, range, refuel, within)

    @Test
    fun theTankThenTheTrip() = assertEquals(
        listOf("32 l · saisie par vous · Autonomie 550 km", "4,1 l prévus · 5,2 l/100 km · environ 7,18 € d'énergie"),
        lines(typed, outlook(use(typed, RefuelNeed.NOT_NEEDED, 556.0), Money.of(7.18, Provenance.MANUAL)))
            .map { it.replace('\u00a0', ' ').replace('\u202f', ' ') },
    )

    @Test
    fun aRefuelToPlanIsSaidAndAnUnknownPriceIsNotGuessed() {
        val level = Sourced.estimated(6.0)
        val needed = use(level, RefuelNeed.NEEDED, within = 47.0)
        assertEquals(
            listOf(
                "6 l · estimation · Plein à prévoir d'ici 40 km environ, pour garder 50 km de réserve",
                "4,1 l prévus · 5,2 l/100 km",
            ),
            lines(level, outlook(needed, Money.unknown("price"), MissingFigure.ENERGY_PRICE)),
        )
    }

    @Test
    fun aMissingFigureIsAskedFor() {
        val ask = "Indiquez le carburant restant pour voir l'autonomie"
        assertEquals(listOf(ask), lines(null, null))
        assertEquals(
            listOf("Indiquez la consommation moyenne du véhicule"),
            lines(null, outlook(null, Money.unknown("consumption"), MissingFigure.CONSUMPTION)),
        )
        assertEquals(listOf("32 l · saisie par vous"), lines(typed, null))
    }
}
