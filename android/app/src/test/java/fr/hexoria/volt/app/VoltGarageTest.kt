package fr.hexoria.volt.app

import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.app.ui.VoltRouteSummary
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Alpha 3, milestone J1: the garage drives the vehicle the estimates use, without the native core. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltGarageTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun clean() {
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
    }

    @After
    fun forget() = VoltGarage.resetForTests()

    @Test
    fun theCarAssumesNoBatteryBeforeAVehicleOrALevelIsGiven() {
        // Read first: the trip memory outlives a test, and would bring back the garage of the one that installed it.
        VoltGarage.get(app)
        // Both live as long as the process, with the level of the tests before.
        VoltSetup.estimate.clear()
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
        VoltSetup.start(app)
        val car = VoltCarVehicleSource(app)
        assertFalse(car.hasBattery())
        assertFalse(car.burnsFuel())
        VoltSetup.enterManual(app, 80.0)
        assertTrue(car.hasBattery())
    }

    @Test
    fun newDriverStartsWithAnEmptyGarageAndNoBatterySource() {
        VoltSetup.start(app)
        assertTrue(VoltGarage.get(app).vehicles.isEmpty())
        assertNull(VoltVehicle.provider)
    }

    @Test
    fun driverWhoTypedALevelKeepsTheirVehicle() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { putFloat("volt_manual_soc", 60f) }
        VoltSetup.start(app)
        assertEquals("peugeot-e208-2020", VoltGarage.get(app).selectedId)
    }

    /** Alpha 6 campaign: 12 % typed with an empty garage said « a charge is needed » and planned none. */
    @Test
    fun aLevelWithoutAVehicleAsksForTheVehicle() {
        VoltSetup.start(app)
        VoltSetup.enterManual(app, 12.0)
        assertNotNull(VoltVehicle.freshBattery())
        assertEquals(app.getString(R.string.volt_route_no_vehicle), VoltRouteSummary.vehiclePrompt(app)?.text)

        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        assertNull(VoltRouteSummary.vehiclePrompt(app))
    }

    @Test
    fun aRouteBeingPlannedIsBuiltAgainForAnotherVehicleOnly() {
        val controller = mock(RoutingController::class.java)
        `when`(controller.isPlanning).thenReturn(true)
        mockStatic(RoutingController::class.java).use { routing ->
            routing.`when`<RoutingController> { RoutingController.get() }.thenReturn(controller)
            val e208 = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
            VoltGarage.update(app) { it.put(e208) }
            verify(controller, times(1)).onRoutingOptionsChanged()

            VoltGarage.update(app) { it.put(e208.copy(name = "Ma voiture")) }
            verify(controller, times(1)).onRoutingOptionsChanged()
        }
    }

    @Test
    fun petrolCarGetsNoBatteryFiguresAndTheTypedLevelIsDropped() {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltSetup.enterManual(app, 70.0)
        assertNotNull(VoltVehicle.freshBattery())

        val clio = GarageEntries.manualFuel("clio", "Clio", Powertrain.PETROL, FuelType.SP95_E10, 5.8)
        VoltGarage.update(app) { it.put(clio).select("clio") }
        assertNull(VoltVehicle.provider)
        assertNull(VoltSetup.manual.lastBattery)
        assertEquals("PETROL", VoltGarage.telemetryProfile(app, "peugeot-e208-2020"))
    }

    @Test
    fun switchingElectricVehicleUsesItsCapacityAndForgetsTheOldLevel() {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltSetup.enterManual(app, 55.0)
        val kona = GarageVehicle.fromProfile(VehicleProfile.HYUNDAI_KONA_SX2_48)
        VoltGarage.update(app) { it.put(kona).select(kona.id) }
        assertEquals(48.4, VoltVehicle.profile.usableCapacityKwh, 0.0)
        assertNull(VoltSetup.manual.lastBattery)
    }

    /** In guidance, to another car and back: the same level on the same road gives the same arrival. */
    @Test
    fun theArrivalIsTheSameBackFromAnotherVehicle() {
        val e208 = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
        val clio = GarageEntries.manualFuel("clio", "Clio", Powertrain.PETROL, FuelType.SP95_E10, 5.8)
        val kona = GarageVehicle.fromProfile(VehicleProfile.HYUNDAI_KONA_SX2_48)
        VoltGarage.update(app) { it.put(e208).put(clio).put(kona) }
        VoltVehicle.setNavigating(true)
        try {
            fun arrival(km: Double) = VoltVehicle.arrivalRange(km, km / 80 * 3600)
            // One point every two kilometres, read several times as in guidance.
            for (step in 0..33) {
                VoltSetup.enterManual(app, 95.0 - step)
                repeat(4) { arrival(116.0 - 2 * step - it / 2.0) }
            }
            val before = arrival(50.0)!!
            val ratio = VoltVehicle.inTripRatio()
            assertTrue("$ratio", ratio > 1.01)

            VoltGarage.update(app) { it.select(clio.id) }
            assertNull(arrival(50.0))
            VoltGarage.update(app) { it.select(e208.id) }
            assertEquals(before.centralSocPercent, arrival(50.0)!!.centralSocPercent, 0.1)
            assertEquals(ratio, VoltVehicle.inTripRatio(), 0.001)

            // Twenty kilometres driven with the other car are not energy this one saved.
            VoltGarage.update(app) { it.select(clio.id) }
            VoltGarage.update(app) { it.select(e208.id) }
            for (step in 0..2) {
                VoltSetup.enterManual(app, 62.0 - step)
                repeat(4) { arrival(30.0 - 2 * step - it / 2.0) }
            }
            assertEquals(ratio, VoltVehicle.inTripRatio(), 0.02)

            // What one electric car showed says nothing of another.
            VoltGarage.update(app) { it.select(kona.id) }
            VoltSetup.enterManual(app, 62.0)
            arrival(30.0)
            assertEquals(1.0, VoltVehicle.inTripRatio(), 0.001)
        } finally {
            VoltVehicle.setNavigating(false)
            VoltSetup.manual.clear()
            VoltSetup.estimate.clear()
        }
    }

    @Test
    fun garageSurvivesARestart() {
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.HYUNDAI_KONA_SX2_48)) }
        VoltGarage.resetForTests()
        assertEquals("hyundai-kona-sx2-48", VoltGarage.get(app).selectedId)
    }

    @Test
    fun learnedConsumptionStaysWithItsVehicle() {
        val e208 = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
        val kona = GarageVehicle.fromProfile(VehicleProfile.HYUNDAI_KONA_SX2_48)
        VoltGarage.update(app) { it.put(e208).put(kona) }
        VoltSetup.start(app)
        VoltGarage.recordLearning(
            app,
            e208.id,
            LearnedConsumption(1.12, 3, 180.0, engineVersion = fr.hexoria.volt.ev.energy.EnergyEngine.VERSION),
        )
        assertEquals(1.12, VoltVehicle.estimator.correctionFactor, 1e-9)

        VoltGarage.update(app) { it.select(kona.id) }
        assertEquals(1.0, VoltVehicle.estimator.correctionFactor, 1e-9)

        VoltGarage.update(app) { it.select(e208.id) }
        assertEquals(1.12, VoltVehicle.estimator.correctionFactor, 1e-9)
    }

    @Test
    fun factorLearnedBeforeTheGarageMovesToTheDriversVehicle() {
        PreferenceManager.getDefaultSharedPreferences(app).edit {
            putFloat("volt_manual_soc", 60f)
            putFloat(VoltRouteCharging.KEY_CORRECTION, 1.1f)
        }
        VoltSetup.start(app)
        // energy-2.0: the factor learned against the Alpha 1-3 model moves to the vehicle but is kept for reference
        // only; the physics engine already counts what it compensated (cold, heating, climbs).
        val learned = VoltGarage.selected(app)!!.learned
        assertEquals(fr.hexoria.volt.ev.energy.EnergyEngine.VERSION, learned.engineVersion)
        assertEquals(1.1, learned.legacyFactor!!, 1e-6)
        assertEquals(1.0, VoltVehicle.estimator.correctionFactor, 1e-6)
    }

    /** Its level can be typed and is followed, but it never passes for the arrival or the range of an electric car. */
    @Test
    fun aPlugInHybridUsesItsBatteryFirst() {
        val hybrid = GarageVehicle(
            id = "phev",
            name = "PHEV",
            powertrain = Powertrain.PLUG_IN_HYBRID,
            battery = BatterySpec(Sourced.manual(10.0)),
            fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = Sourced.manual(6.5)),
        )
        val route = List(100) { RouteSegment(1.0, 80.0) }
        VoltGarage.update(app) { it.put(hybrid).select(hybrid.id) }
        val unknown = VoltFuel.outlook(app, route)!!
        assertTrue(MissingFigure.BATTERY_LEVEL in unknown.missing)
        assertEquals(VoltNavBattery.Level.WARNING, VoltRouteSummary.departure(app, true)!!.level)

        VoltSetup.enterManual(app, 90.0)
        val departure = VoltRouteSummary.departure(app, true)!!
        assertEquals(VoltNavBattery.Level.NORMAL, departure.level)
        assertTrue(departure.text, departure.text.startsWith("Departure: 90"))
        assertNull(VoltRouteSummary.departure(app, false))
        val telemetry = VoltVehicle.snapshot(100.0, 4500.0)
        assertEquals(90.0, telemetry.battery!!.socPercent, 0.0)
        assertNull(telemetry.arrival)
        assertNull(telemetry.range)
        assertNull(hybrid.toEnergyProfile())
        val known = VoltFuel.outlook(app, route)!!
        assertTrue(known.fuel!!.liters < unknown.fuel!!.liters)
        assertTrue(known.battery!!.kwh in 6.0..7.5)
        val text = VoltFuelText.trip(app, known)!!
        assertTrue(text, "Battery first" in text)
        assertTrue(VoltFuelText.trip(app, unknown)!!.contains("enter the battery level"))

        // Both ranges are there for the vehicle screen, and the tank can be given beside the battery.
        assertTrue(VoltFuel.electricKm(app)!! in 35.0..70.0)
        assertNull(VoltFuelLevel.of(app))
        assertNull(VoltFuelLevel.besideBattery(app)!!.liters)
        val line = TextView(ContextThemeWrapper(app, R.style.MwmTheme))
        assertTrue(VoltRouteCost.askFuel(line, VoltFuel.outlook(app, route)) {})
        assertTrue(line.hasOnClickListeners())
        VoltFuel.typed(app, hybrid.id, 20.0)
        assertFalse(VoltRouteCost.askFuel(line, VoltFuel.outlook(app, route)) {})
        assertEquals("20 l", VoltFuelLevel.besideBattery(app)!!.liters)
        assertTrue(VoltFuelLevel.besideBattery(app)!!.rangeKm!! in 200..450)

        // From the catalogue: no consumption with an empty battery yet. Asked for, with the battery's part still said.
        VoltGarage.update(app) { it.put(hybrid.copy(fuel = FuelSpec(FuelType.SP95_E10))) }
        val asked = VoltFuelText.trip(app, VoltFuel.outlook(app, route)!!)!!.lines()
        assertTrue(asked[0], "Battery first" in asked[0])
        assertEquals("Enter this vehicle's consumption with an empty battery", asked[1])
        VoltGarage.update(app) { it.put(hybrid) }

        // Another car: neither its battery nor its level is used.
        VoltGarage.update(app) {
            it.put(GarageEntries.manualFuel("d", "Diesel", Powertrain.DIESEL, FuelType.DIESEL, 5.5)).select("d")
        }
        assertNull(VoltFuel.outlook(app, route)!!.battery)
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    /** No adapter, and an electric car's level typed before: a car with an engine only shows nothing of a battery. */
    @Test
    fun aPetrolCarWithoutAnAdapterShowsNoBattery() {
        VoltSetup.enterManual(app, 72.0)
        val petrol = GarageEntries.manualFuel("p", "Petrol", Powertrain.PETROL, FuelType.SP95_E10, 6.0)
        VoltGarage.update(app) { it.put(petrol).select(petrol.id) }
        VoltSetup.start(app)
        val telemetry = VoltVehicle.snapshot(100.0, 4500.0)
        assertNull(telemetry.battery)
        assertNull(telemetry.arrival)
        assertNull(telemetry.range)
        assertNull(petrol.toEnergyProfile())
        assertNull(VoltRouteSummary.departure(app, true))
        assertFalse(VoltCarVehicleSource(app).hasBattery())
        // Its trip is worked out without any level to give first.
        assertTrue(VoltFuel.outlook(app, List(100) { RouteSegment(1.0, 90.0) })!!.fuel!!.liters > 0)
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }

    @Test
    fun aTripFarFromTheSheetFigureSaysWhy() {
        val petrol = GarageEntries.manualFuel("p", "Petrol", Powertrain.PETROL, FuelType.SP95_E10, 7.8)
        VoltGarage.update(app) { it.put(petrol).select(petrol.id) }
        val slow = VoltFuel.outlook(app, List(5) { RouteSegment(1.0, 20.0) })!!
        assertTrue(slow.fuel!!.averageL100km > 8.7)
        assertTrue(VoltFuelText.why(app, petrol, slow)!!.startsWith("Vehicle average: 7.8 l/100 km"))
        val close = slow.copy(fuel = slow.fuel!!.copy(averageL100km = 8.0))
        assertNull(VoltFuelText.why(app, petrol, close))
        val sheet = petrol.fuel!!.copy(consumptionL100km = Sourced.estimated(7.8, "WLTP"))
        val plugIn = petrol.copy(powertrain = Powertrain.PLUG_IN_HYBRID, battery = BatterySpec(Sourced.manual(10.0)))
        assertTrue(
            VoltFuelText.why(app, plugIn, slow.copy(powertrain = Powertrain.PLUG_IN_HYBRID))!!.startsWith("Vehicle"),
        )
        assertTrue(VoltFuelText.why(app, petrol.copy(fuel = sheet), slow)!!.startsWith("Catalogue figure: 7.8"))
        VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
    }
}
