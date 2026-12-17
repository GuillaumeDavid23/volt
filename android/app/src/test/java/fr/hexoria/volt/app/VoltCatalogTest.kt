package fr.hexoria.volt.app

import fr.hexoria.volt.app.ui.VoltVehicleWelcome
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.CatalogChoice
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.VehicleCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Alpha 3, milestone J2: the shipped catalogue and the one-time vehicle offer, without the native core. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltCatalogTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun clean() {
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
    }

    @After
    fun forget() = VoltGarage.resetForTests()

    @Test
    fun catalogueShipsInTheApkWithItsAttributions() {
        val catalog = VoltCatalog.get(app)
        assertTrue(catalog.entries.size > 1000)
        assertTrue(catalog.attributions.any { it.contains("CDLA-Permissive-2.0") })
        assertTrue(catalog.attributions.any { it.contains("Licence Ouverte") })
    }

    @Test
    fun pickingACatalogueElectricCarGivesBatteryFiguresAtOnce() {
        val entry = (
            VoltCatalog.get(app).search("kona electric 2024")
                .first { it is CatalogChoice.Open } as CatalogChoice.Open
            ).entry
        VoltGarage.update(app) { it.put(VehicleCatalog.toVehicle(entry, "kona")) }
        assertEquals("kona", VoltGarage.get(app).selectedId)
        VoltSetup.enterManual(app, 55.0)
        assertNotNull(VoltVehicle.freshBattery())
        assertEquals(entry.usableKwh!!, VoltVehicle.profile.usableCapacityKwh, 0.0)
    }

    @Test
    fun pickingACatalogueHybridGivesNoBatterySource() {
        val entry = VoltCatalog.get(app).entries.first { it.powertrain == Powertrain.HYBRID }
        VoltGarage.update(app) { it.put(VehicleCatalog.toVehicle(entry, "hybrid")) }
        VoltSetup.start(app)
        assertNull(VoltVehicle.provider)
    }

    @Test
    fun vehicleOfferIsMadeOnceAndOnlyToAnEmptyGarage() {
        assertTrue(VoltVehicleWelcome.shouldOffer(app))
        VoltVehicleWelcome.markDone(app)
        assertFalse(VoltVehicleWelcome.shouldOffer(app))
    }
}
