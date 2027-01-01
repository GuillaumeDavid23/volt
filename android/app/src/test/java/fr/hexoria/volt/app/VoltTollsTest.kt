package fr.hexoria.volt.app

import android.os.Looper
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripStop
import kotlin.math.hypot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The tolls of the A1 with the shipped grids; the engine is simulated. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltTollsTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var framework: MockedStatic<Framework>

    private val before = 49.10 to 2.60
    private val chamant = 49.21600 to 2.62749

    /** Away from the station of Ressons, on the straight line to the next one. */
    private val field = 49.50 to 2.60
    private val roye = 49.70606 to 2.76919
    private val town = 49.70000 to 2.79000
    private val fresnes = 50.32505 to 2.91070
    private val after = 50.40 to 2.95
    private val direct = profile(before, chamant, fresnes, after)

    @Before
    fun setUp() {
        framework = mockStatic(Framework::class.java)
        framework.`when`<DoubleArray> { Framework.nativeGetRouteVariantEnergyProfile(0) }.thenReturn(direct)
        framework.`when`<DoubleArray> { Framework.nativeGetRouteEnergyProfile() }
            .thenReturn(profile(before, chamant, field, roye, town, roye, fresnes, after))
        VoltTolls.forgetForTests()
        VoltGarage.resetForTests()
        val car = GarageVehicle(
            id = "car",
            name = "Car",
            powertrain = Powertrain.PETROL,
            fuel = FuelSpec(FuelType.SP95_E10),
            tollClass = Sourced.manual(TollClass.CLASS_1),
        )
        VoltGarage.update(app) { it.put(car).select(car.id) }
        VoltRouteAlternatives.readShapes(listOf(variant))
    }

    @After
    fun tearDown() {
        VoltRouteAlternatives.forget()
        VoltTolls.forgetForTests()
        VoltGarage.resetForTests()
        framework.close()
    }

    private val variant = RouteVariant.fromFlat(doubleArrayOf(1.0, 160_000.0, 5_400.0, 110_000.0, 150_000.0)).single()

    /** The points of a route in straight lines at 30 m/s, as the engine gives them. */
    private fun profile(vararg points: Pair<Double, Double>): DoubleArray {
        var m = 0.0
        return points.flatMapIndexed { i, (lat, lon) ->
            if (i > 0) m += hypot((lat - points[i - 1].first) * 110_574, (lon - points[i - 1].second) * 72_000)
            listOf(lat, lon, m, m / 30, 100.0)
        }.toDoubleArray()
    }

    private fun option(stationId: String?, shown: Boolean): TripOption {
        val stops = listOfNotNull(stationId).map {
            val station = ChargingStation(it, it, town.first, town.second, 120.0, setOf(Connector.CCS), source = "t")
            TripStop(ChargeStop(StationOnRoute(station, 60.0, 3.0), 20.0, 80.0, 1_800.0), 2_000.0)
        }
        return TripOption.drive(TripOptionId(1, 0), variant, Money.unknown("test"))
            .copy(active = shown, checked = shown, stops = stops)
    }

    private fun eur(option: TripOption): Double {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            VoltTolls.of(app, option)?.let { return (it as TollEstimate.Priced).eur }
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
        error("no toll")
    }

    /** Its price must not change back when the driver looks at another route. */
    @Test
    fun aCardKeepsTheTollOfItsRouteThroughTheCharger() {
        assertEquals("not built yet", 18.9, eur(option("Roye", shown = false)), EPS)
        assertEquals("leaves and comes back at Roye", 17.3, eur(option("Roye", shown = true)), EPS)
        assertEquals("another route is shown", 17.3, eur(option("Roye", shown = false)), EPS)
        assertEquals("another charger", 18.9, eur(option("Elsewhere", shown = false)), EPS)
        assertEquals("no charge", 18.9, eur(option(null, shown = false)), EPS)
    }

    @Test
    fun aRouteWithoutTollIsNotPriced() {
        assertNull(VoltTolls.of(app, option("Roye", shown = true).copy(toll = TollInfo.None)))
    }

    private companion object {
        const val EPS = 1e-9
    }
}
