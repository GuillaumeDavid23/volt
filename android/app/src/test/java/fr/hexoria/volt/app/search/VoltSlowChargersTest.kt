package fr.hexoria.volt.app.search

import android.location.Location
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.R as SdkR
import app.organicmaps.sdk.search.Popularity
import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The search list with the setting « hide chargers under 22 kW »: the real garage, catalogue and level. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltSlowChargersTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private val slow = charger("slow", 50.03)
    private val fast = charger("fast", 50.4)
    private val unknown = charger("not in the catalogue", 50.05)
    private val town = result("town", "Ville", 50.03)
    private val all = arrayOf(slow, fast, unknown, town)

    @Before
    fun setUp() {
        clean()
        install(station("slow", 50.03, 7.4), station("fast", 50.4, 150.0))
        `when`(MwmApplication.from(app).locationHelper.savedLocation).thenReturn(
            Location("test").apply {
                latitude = 50.0
                longitude = 2.0
            },
        )
        hide(true)
        VoltVehicle.use(VoltSetup.manual, VehicleProfile.PEUGEOT_E208_2020)
    }

    @After
    fun clean() {
        `when`(MwmApplication.from(app).locationHelper.savedLocation).thenReturn(null)
        VoltSlowChargers.forgetForTests()
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltVehicle.use(null)
        install()
    }

    private fun hide(on: Boolean) = VoltGarage.update(app) {
        it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020).copy(chargeChoice = choice(on)))
    }

    private fun choice(on: Boolean) = ChargeChoicePrefs(hideSlow = on)

    private fun install(vararg stations: ChargingStation) =
        VoltRouteCharging.Stations.of(IrvePack.Result(emptyList(), stations.toList())).install()

    private fun station(id: String, lat: Double, kw: Double) =
        ChargingStation(id, id, lat, 2.0, kw, setOf(Connector.CCS), source = "test")

    private fun charger(name: String, lat: Double) =
        result(name, app.getString(SdkR.string.type_amenity_charging_station), lat)

    private fun result(name: String, type: String, lat: Double) = SearchResult(
        name,
        SearchResult.Description(type, "", Distance.EMPTY, "", 0, 0, 0, false),
        lat,
        2.0,
        intArrayOf(),
        intArrayOf(),
        Popularity.defaultInstance(),
    )

    private fun shown(results: Array<SearchResult> = all) = VoltSlowChargers.visible(app, results).map { it.name }

    @Test
    fun `only the chargers known to be slow leave the list`() {
        VoltSetup.manual.enter(90.0)
        assertEquals(listOf("fast", "not in the catalogue", "town"), shown())
    }

    @Test
    fun `nothing is hidden when the setting is off`() {
        hide(false)
        assertEquals(4, shown().size)
    }

    @Test
    fun `a slow charger comes back when the battery reaches no faster one`() {
        VoltSetup.manual.enter(12.0)
        assertEquals(12.0, VoltVehicle.freshBattery()!!.socPercent, 0.0)
        assertEquals(4, shown().size)
    }

    @Test
    fun `the car says why a slow charger is back and only then`() {
        val car = VoltCarChargersSource(app)
        VoltSetup.manual.enter(90.0)
        assertEquals(3, car.visible(all).size)
        assertEquals(null, car.slowNote(slow))
        VoltSlowChargers.forgetForTests()
        VoltSetup.manual.enter(12.0)
        assertEquals(app.getString(R.string.volt_slow_back), car.slowNote(slow))
        assertEquals(listOf(null, null, null), listOf(fast, unknown, town).map(car::slowNote))
        hide(false)
        assertEquals(null, car.slowNote(slow))
    }

    @Test
    fun `a list with only slow chargers is not emptied`() = assertEquals(listOf("slow"), shown(arrayOf(slow)))
}
