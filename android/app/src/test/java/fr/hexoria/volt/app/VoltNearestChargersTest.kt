package fr.hexoria.volt.app

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltNearestChargersTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    @After
    fun reset() {
        VoltGarage.resetForTests()
        VoltVehicle.use(null)
        install()
    }

    private fun install(vararg stations: ChargingStation) =
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), stations.toList())).install()

    private fun station(id: String, lat: Double, connector: Connector = Connector.CCS) = ChargingStation(
        id = id,
        name = id,
        lat = lat,
        lon = 2.0,
        maxPowerKw = 100.0,
        connectors = setOf(connector),
        source = "test",
    )

    private fun ids() = VoltNearestChargers.around(50.0, 2.0, VoltNearestChargers.car(app))?.stations?.map { it.id }

    @Test
    fun `a missing catalogue is not an absence of chargers`() = assertNull(ids())

    @Test
    fun `the selected car and its level decide`() {
        install(station("near", 50.03), station("far", 50.4), station("chademo", 50.02, Connector.CHADEMO))
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(null, VehicleProfile.PEUGEOT_E208_2020)
        assertEquals(listOf("near", "far"), ids())
        assertNull(VoltNearestChargers.around(50.0, 2.0, VoltNearestChargers.car(app))?.withinReach)

        VoltVehicle.use(ManualVehicleDataProvider().apply { enter(12.0) }, VehicleProfile.PEUGEOT_E208_2020)
        assertEquals(listOf("near"), ids())
        assertEquals(true, VoltNearestChargers.around(50.0, 2.0, VoltNearestChargers.car(app))?.withinReach)
    }

    @Test
    fun `without a car with a battery nothing is said compatible`() {
        install(station("chademo", 50.02, Connector.CHADEMO))
        assertNull(VoltNearestChargers.car(app))
        assertNotNull(ids())
        val petrol = GarageEntries.manualFuel("p", "p", Powertrain.PETROL, FuelType.SP95_E10)
        VoltGarage.update(app) { it.put(petrol) }
        assertNull(VoltNearestChargers.car(app))
    }

    @Test
    fun `the chargers of Luxembourg are there with the French ones, and say where they come from`() {
        val abroad = VoltRouteCharging.abroad(app)
        assertTrue("${abroad.size}", abroad.size > 500)
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), listOf(station("near", 50.03))), abroad).install()
        assertEquals(abroad.size + 1, VoltRouteCharging.stationCount)
        val motorway = checkNotNull(VoltRouteCharging.chargerSummaryAt(49.54182, 6.12095))
        assertEquals("Chargy", motorway.network)
        assertEquals(400.0, motorway.maxPowerKw, 0.0)
        assertEquals(IrvePack.CHARGY, motorway.source)
        assertTrue("Luxembourg" in VoltUnknownArea.CHARGERS)
        assertFalse("no fuel price there", "Luxembourg" in VoltUnknownArea.FUEL)
    }
}
