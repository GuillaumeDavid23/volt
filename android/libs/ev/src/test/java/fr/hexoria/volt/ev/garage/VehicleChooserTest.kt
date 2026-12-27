package fr.hexoria.volt.ev.garage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** On the catalogue the app ships. */
class VehicleChooserTest {
    private val catalog =
        VehicleCatalog.parse(File("../../app/src/main/assets/volt/${VehicleCatalog.FILE_NAME}").readText())
    private val chooser = VehicleChooser(catalog, YEAR)

    private fun versions(make: String, model: String, year: Int?, p: Powertrain) =
        chooser.versions(make, model, year, p).map { it.choice }

    @Test
    fun `both batteries of the Kona sold in 2026 are offered once`() {
        val konas = versions("Hyundai", "Kona Electric", 2026, Powertrain.ELECTRIC).map { choice ->
            VehicleChooser.vehicle(choice, "k", 2026).battery!!.usableKwh!!.value
        }
        assertEquals(listOf(48.4, 65.4), konas.sorted())
        assertTrue(chooser.versions("Hyundai", "Kona Electric", 2026, Powertrain.ELECTRIC).all { it.exactYear })
    }

    @Test
    fun `each make is listed once whatever the source writes`() {
        val keys = chooser.makes.map { VehicleCatalog.normalize(it).replace(" ", "") }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(chooser.makes.containsAll(listOf("Citroën", "BMW", "Mercedes-Benz", "MG", "Škoda", "Peugeot")))
        chooser.makes.forEach { assertTrue(it, chooser.models(it).isNotEmpty()) }
    }

    @Test
    fun `no step is a dead end`() {
        for (make in chooser.makes) {
            for (model in chooser.models(make)) {
                for (year in chooser.years(make, model) + null) {
                    val kinds = chooser.powertrains(make, model, year)
                    assertTrue("$make $model $year", kinds.isNotEmpty())
                    kinds.forEach { assertTrue("$make $model $year $it", versions(make, model, year, it).isNotEmpty()) }
                }
            }
        }
    }

    @Test
    fun `an e-208 of 2020 is the profile checked by hand first`() {
        val first = versions("Peugeot", "e-208", 2020, Powertrain.ELECTRIC).first() as CatalogChoice.Curated
        assertEquals("Peugeot e-208 (2020)", first.title)
        val v = VehicleChooser.vehicle(first, "id", 2020)
        assertEquals(first.profile.id, v.catalogId)
        assertEquals("id", v.id)
    }

    @Test
    fun `an older petrol car gets its figures and says they are an estimate`() {
        assertTrue(Powertrain.PETROL in chooser.powertrains("Renault", "Clio", 2013))
        val choices = chooser.versions("Renault", "Clio", 2013, Powertrain.PETROL)
        assertTrue(choices.all { it.exactYear })
        val v = VehicleChooser.vehicle(choices.first().choice, "id", 2013)
        assertEquals("Renault Clio (2013)", v.name)
        assertEquals(2013, v.year)
        assertEquals(Provenance.PROVIDER, v.massKg?.provenance)
        val consumption = v.fuel?.consumptionL100km
        assertEquals(Provenance.ESTIMATED, consumption?.provenance)
        assertTrue(consumption?.source, consumption?.source.orEmpty().startsWith("NEDC"))
        // No source gives the tank: it stays unknown until the driver says it.
        assertNull(v.fuel?.tankLiters)
    }

    @Test
    fun `a year the sources skip offers the nearest version and says so`() {
        val choices = chooser.versions("Renault", "Clio", 2018, Powertrain.PETROL)
        assertTrue(choices.isNotEmpty())
        assertFalse(choices.any { it.exactYear })
        assertEquals("Renault Clio (2018)", VehicleChooser.vehicle(choices.first().choice, "id", 2018).name)
    }

    @Test
    fun `a car without a fast charging socket is not sent to one`() {
        val zoe = versions("Renault", "Zoe", 2015, Powertrain.ELECTRIC).filterIsInstance<CatalogChoice.Open>()
            .first { it.entry.noDc }
        val battery = VehicleCatalog.toVehicle(zoe.entry, "id").battery
        assertNull(battery?.maxDcKw)
        assertEquals(22.0, battery?.planningCurve()?.value?.peakKw ?: 0.0, 0.0)
        assertFalse(battery?.connectors.orEmpty().any { it.name == "CCS" })
    }

    /** In no open dataset: checked by hand (docs/volt/VEHICLE_CATALOG.md). */
    @Test
    fun `the Hyundai Inster is found with both batteries`() {
        assertTrue("Inster" in chooser.models("Hyundai"))
        for (year in listOf(2025, 2026)) {
            val choices = chooser.versions("Hyundai", "Inster", year, Powertrain.ELECTRIC)
            assertTrue(choices.all { it.exactYear })
            val vehicles = choices.map { VehicleChooser.vehicle(it.choice, "id", year) }
            assertEquals(listOf("42 kWh", "49 kWh", "Cross 49 kWh"), vehicles.map { it.variant })
            assertEquals(listOf(39.0, 46.0, 46.0), vehicles.map { it.battery?.usableKwh?.value })
            assertTrue(vehicles.all { it.toEnergyProfile() != null })
        }
        assertEquals(3, catalog.search("inster").size)
        assertEquals(2, catalog.search("hyundai inster 49").size)
    }

    @Test
    fun `every kind of powertrain can be chosen`() {
        val kinds = catalog.entries.map { it.powertrain }.toSet()
        assertEquals(Powertrain.entries.toSet(), kinds)
        // Whatever the source, a petrol car has a consumption and an electric car a battery.
        catalog.entries.forEach { e ->
            val v = VehicleCatalog.toVehicle(e, "id")
            if (e.powertrain == Powertrain.ELECTRIC) assertTrue(e.id, v.battery?.usableKwh != null)
            if (e.powertrain.burnsFuel) assertTrue(e.id, v.fuel != null)
        }
    }

    private companion object {
        const val YEAR = 2026
    }
}
