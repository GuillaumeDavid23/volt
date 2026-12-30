package fr.hexoria.volt.app

import android.app.Application
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.traffic.MeasuredTraffic
import fr.hexoria.volt.ev.traffic.StationSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The emulator scenario refuses the first charger only, so that the repair finds another one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltScenarioReceiverTest {
    private fun stop(id: String, lon: Double) = ChargeStop(
        StationOnRoute(ChargingStation(id, id, 47.3, lon, 150.0, setOf(Connector.CCS), source = "t"), 30.0, 0.3),
        20.0,
        60.0,
        600.0,
    )

    private fun scenario(all: Boolean) = VoltScenarioReceiver.SlowRepair(all) { _, s ->
        val station = s.stationOnRoute.station
        MapObject.createMapObject(MapObject.POI, station.id, "", station.lat, station.lon)
    }

    private fun VoltScenarioReceiver.SlowRepair.at(s: ChargeStop) = place(RuntimeEnvironment.getApplication(), s)

    @Test
    fun onlyTheFirstChargerIsAtSea() {
        val s = scenario(all = false)
        assertFalse(s.started)
        repeat(2) { assertEquals(VoltScenarioReceiver.SEA_LAT, s.at(stop("a", 5.0)).lat, 0.0) }
        assertTrue(s.started)
        assertEquals(47.3, s.at(stop("b", 5.1)).lat, 0.0)
    }

    @Test
    fun orAllOfThemAtDifferentPlaces() {
        val s = scenario(all = true)
        val a = s.at(stop("a", 5.0))
        val b = s.at(stop("b", 5.1))
        assertEquals(VoltScenarioReceiver.SEA_LAT, b.lat, 0.0)
        assertNotEquals(a.lon, b.lon, 0.001)
    }

    @Test
    fun distancesAreToldInMetres() {
        // The index of the unit is the one of the engine: metres, kilometres, feet, miles.
        val told = listOf(0, 1, 2, 3).map { VoltScenarioReceiver.metres(Distance(2.0, "2", it.toByte())) }
        assertEquals(listOf(2.0, 2000.0, 0.6096, 3218.688), told)
    }

    @Test
    fun theJamIsHalfWayAndSlowerThanTheRoute() {
        // 20 km at 72 km/h, north: a point every 100 m.
        val route = (0..200).map { RoutePoint(49.0 + it * 100 / 111_320.0, 2.0, it * 100.0, it * 5.0) }
        val profile = route.flatMap { listOf(it.lat, it.lon, it.distM, it.timeS, 0.0) }.toDoubleArray()
        val site = VoltScenarioReceiver.jamOn(profile)!!
        val measured = MeasuredTraffic(route).place(listOf(StationSpeed("s", 2.0, 0)), mapOf("s" to site), 0).single()
        assertEquals(10_000.0, measured.startM, 1.0)
        assertEquals(1_000.0, measured.lengthM, 1.0)
        assertTrue("${measured.delayS} s", measured.delayS > 1_700)
        assertEquals(null, VoltScenarioReceiver.jamOn(doubleArrayOf()))
    }

    /** The two vehicles of tools/volt-e2e/car.sh: without them its captures would show no battery. */
    @Test
    fun theCarsOfTheScenarioAreInTheCatalogue() {
        val catalog = VoltCatalog.get(RuntimeEnvironment.getApplication())
        val electric = VoltScenarioReceiver.driving(Garage(), catalog, "openev:peugeot/e_208/2024/e_208")
        assertEquals(Powertrain.ELECTRIC, electric.selected?.powertrain)
        val petrol = VoltScenarioReceiver.driving(electric, catalog, "ademe:renault|clio|clio (91ch)|petrol|sp95_e10")
        assertEquals(Powertrain.PETROL, petrol.selected?.powertrain)
        assertEquals(null, VoltScenarioReceiver.driving(petrol, catalog, VoltScenarioReceiver.NO_CAR).selected)
    }
}
