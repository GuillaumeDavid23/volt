package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.routing.VehicleSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageTest {
    private val e208 = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    private val clio = GarageVehicle(
        id = "clio",
        name = "Clio",
        powertrain = Powertrain.PETROL,
        fuel = FuelSpec(FuelType.SP95_E10, consumptionL100km = Sourced.manual(5.8)),
        obdAdapter = "AA:BB:CC:DD:EE:FF",
    )

    @Test
    fun aCapacityStaysInOnePieceOnScreen() {
        assertEquals("Kona Electric 48\u00A0kWh (2023+)", clio.copy(name = "Kona Electric 48 kWh (2023+)").nameOnScreen)
        assertEquals("Clio", clio.nameOnScreen)
    }

    @Test
    fun appWorksWithoutAnyVehicle() {
        assertEquals(TripVehicle.None, Garage().forNextTrip())
    }

    @Test
    fun firstVehicleIsPreselectedAndOthersKeepTheSelection() {
        val garage = Garage().put(e208).put(clio)
        assertEquals("peugeot-e208-2020", garage.selectedId)
        assertEquals(TripVehicle.Preselected(e208, canChange = true), garage.forNextTrip())
    }

    @Test
    fun askBeforeEachTripShowsEveryVehicleWithTheLastOneSuggested() {
        val garage = Garage().put(e208).put(clio).select("clio").copy(askBeforeEachTrip = true)
        assertEquals(TripVehicle.Ask(listOf(e208, clio), clio), garage.forNextTrip())
    }

    @Test
    fun vehicleNeverChangesDuringNavigationWithoutConfirmation() {
        val garage = Garage().put(e208).put(clio)
        assertSame(garage, garage.select("clio", navigating = true))
        assertEquals("clio", garage.select("clio", navigating = true, confirmedWhileNavigating = true).selectedId)
    }

    @Test
    fun obdAdapterIsOnlyReadForTheVehicleItBelongsTo() {
        val lab = "some-obd-profile"
        val car = e208.copy(obdProfileId = lab)
        val paired = car.copy(obdAdapter = "11:22:33:44:55:66")
        assertTrue(ObdOwnership.mayRead(null, "11:22:33:44:55:66", lab))
        assertFalse(ObdOwnership.mayRead(null, "11:22:33:44:55:66", null))
        assertTrue(ObdOwnership.mayRead(car, "11:22:33:44:55:66", lab))
        assertTrue(ObdOwnership.mayRead(paired, "11:22:33:44:55:66", lab))
        assertFalse(ObdOwnership.mayRead(paired, "99:99:99:99:99:99", lab))
        assertFalse(ObdOwnership.mayRead(car, "11:22:33:44:55:66", "another-profile"))
        assertFalse(ObdOwnership.mayRead(car, "11:22:33:44:55:66", null))
        assertFalse(ObdOwnership.mayRead(clio.copy(obdProfileId = lab), "AA:BB:CC:DD:EE:FF", lab))
    }

    @Test
    fun theAssociationDecidesWhateverTheCatalogueTheCarCameFrom() {
        val lab = "some-obd-profile"
        // Regression found on 17/12: a car picked in the open catalogue never matched the lab profile.
        val open = e208.copy(id = "open", catalogId = "openev:any/car/2024/x", obdProfileId = lab)
        assertTrue(ObdOwnership.mayRead(open, "11:22:33:44:55:66", lab))
        // Not associated: never read, even if it is the only electric car (its identifiers could be another make's).
        assertFalse(ObdOwnership.mayRead(open.copy(obdProfileId = null), "11:22:33:44:55:66", lab))
        assertFalse(ObdOwnership.mayRead(e208, "11:22:33:44:55:66", e208.catalogId))
        assertFalse(ObdOwnership.mayRead(open.copy(obdAdapter = "99:99"), "11:22:33:44:55:66", lab))
    }

    @Test
    fun obdAdapterOnlySuggestsAndNeverWhileDriving() {
        val garage = Garage().put(e208).put(clio)
        assertEquals(clio, garage.suggestionForAdapter("aa:bb:cc:dd:ee:ff", navigating = false))
        assertNull(garage.suggestionForAdapter("aa:bb:cc:dd:ee:ff", navigating = true))
        assertNull(garage.select("clio").suggestionForAdapter("AA:BB:CC:DD:EE:FF", navigating = false))
        assertEquals("peugeot-e208-2020", garage.selectedId)
    }

    @Test
    fun removingTheSelectedVehicleFallsBackToAnother() {
        val garage = Garage().put(e208).put(clio).remove("peugeot-e208-2020")
        assertEquals("clio", garage.selectedId)
        assertNull(garage.remove("clio").selectedId)
    }

    @Test
    fun replacingAVehicleKeepsItsPlace() {
        val garage = Garage().put(e208).put(clio).put(e208.copy(name = "Ma 208"))
        assertEquals(listOf("Ma 208", "Clio"), garage.vehicles.map { it.name })
    }

    @Test
    fun electricCarCannotHaveAFuelTank() {
        assertThrows(IllegalArgumentException::class.java) { e208.copy(fuel = FuelSpec(FuelType.DIESEL)) }
    }

    @Test
    fun catalogueFiguresAreNeverMarkedAsMeasured() {
        val b = e208.battery!!
        assertEquals(Provenance.PROVIDER, b.usableKwh!!.provenance)
        assertEquals(Provenance.ESTIMATED, b.consumptionWhKm!!.provenance)
        assertEquals(Provenance.ESTIMATED, b.dcCurve!!.provenance)
    }

    @Test
    fun energyProfileRoundTripsTheCatalogueProfile() {
        val profile = e208.toEnergyProfile()!!
        assertEquals(46.3, profile.usableCapacityKwh, 0.0)
        assertEquals(160.0, profile.referenceConsumptionWhKm, 0.0)
        assertEquals(VehicleProfile.PEUGEOT_E208_2020.dcCurve.powerKw(30.0), profile.dcCurve.powerKw(30.0), 0.0)
    }

    @Test
    fun unknownCurveUsesACautiousOneBelowThePeak() {
        val car = GarageVehicle(
            id = "x",
            name = "Inconnue",
            powertrain = Powertrain.ELECTRIC,
            battery = BatterySpec(
                usableKwh = Sourced.manual(60.0),
                maxDcKw = Sourced.manual(100.0),
                consumptionWhKm = Sourced.manual(170.0),
            ),
        )
        val curve = car.battery!!.planningCurve()!!
        assertEquals(Provenance.ESTIMATED, curve.provenance)
        assertTrue(curve.value.peakKw <= 100.0)
        assertTrue(curve.value.powerKw(85.0) < VehicleProfile.PEUGEOT_E208_2020.dcCurve.peakKw)
        assertEquals(60.0, car.toEnergyProfile()!!.usableCapacityKwh, 0.0)
    }

    @Test
    fun energyProfileNeedsCapacityConsumptionAndPeakPower() {
        val car = GarageVehicle("y", "Sans données", Powertrain.ELECTRIC, battery = BatterySpec(Sourced.manual(50.0)))
        assertNull(car.toEnergyProfile())
        assertNull(clio.toEnergyProfile())
    }

    @Test
    fun tollClassComesFromTheSizeAndACarWithoutHeightIsSupposedClass1() {
        fun classFor(size: VehicleSize) = clio.copy(size = size).effectiveTollClass()
        assertEquals(TollClass.CLASS_1, classFor(VehicleSize())!!.value)
        assertEquals(Provenance.ESTIMATED, classFor(VehicleSize())!!.provenance)
        assertTrue(clio.tollClassSupposed)
        assertFalse(clio.copy(size = VehicleSize(heightCm = 150)).tollClassSupposed)
        assertNull(classFor(VehicleSize(trailer = true)))
        assertNull(classFor(VehicleSize(weightKg = 4000)))
        assertNull(clio.copy(kind = VehicleKind.VAN).effectiveTollClass())
        assertNull(clio.copy(name = "Renault Master (2015)").effectiveTollClass())
        assertFalse(clio.copy(name = "Renault Master (2015)").tollClassSupposed)
        assertNull(clio.copy(name = "Mon camping-car").effectiveTollClass())
        assertEquals(TollClass.CLASS_1, classFor(VehicleSize(heightCm = 150))!!.value)
        assertEquals(Provenance.ESTIMATED, classFor(VehicleSize(heightCm = 150))!!.provenance)
        assertEquals(TollClass.CLASS_2, classFor(VehicleSize(heightCm = 280, weightKg = 3500))!!.value)
        assertNull(classFor(VehicleSize(heightCm = 280)))
        assertNull(classFor(VehicleSize(heightCm = 150, trailer = true)))
        assertNull(classFor(VehicleSize(heightCm = 320, weightKg = 3500)))
        val typed = Sourced.manual(TollClass.CLASS_2)
        assertEquals(typed, clio.copy(size = VehicleSize(heightCm = 150), tollClass = typed).effectiveTollClass())
    }

    @Test
    fun preferredValueFollowsTheTrustOrder() {
        val catalogue = Sourced.manufacturer(160.0, "fiche")
        val typed = Sourced.manual(175.0)
        val measured = Sourced(168.0, Provenance.MEASURED)
        assertEquals(typed, preferred(catalogue, typed))
        assertEquals(measured, preferred(catalogue, typed, measured))
        assertNull(preferred(Sourced(1.0, Provenance.UNKNOWN), null))
        assertEquals(Provenance.MANUAL, Provenance.of(DataOrigin.MANUAL))
    }
}

class GarageVehicleCorrectionTest {
    private val e208 = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)

    @Test
    fun typedFiguresBecomeManualAndOthersKeepTheirProvenance() {
        val v = e208.corrected(usableKwh = 45.0, consumptionWhKm = e208.battery!!.consumptionWhKm!!.value)
        val b = v.battery!!
        assertEquals(Sourced.manual(45.0), b.usableKwh)
        assertEquals(Provenance.ESTIMATED, b.consumptionWhKm!!.provenance)
        assertEquals(Provenance.PROVIDER, b.maxAcKw!!.provenance)
    }

    @Test
    fun newPeakPowerReplacesAnEstimatedCurveOnly() {
        val v = e208.corrected(maxDcKw = 80.0)
        assertNull(v.battery!!.dcCurve)
        assertEquals(80.0 * 0.8, v.battery!!.planningCurve()!!.value.powerKw(10.0), 1e-9)
        val published = e208.copy(
            battery = e208.battery!!.copy(dcCurve = e208.battery!!.dcCurve!!.copy(provenance = Provenance.MEASURED)),
        )
        assertTrue(published.corrected(maxDcKw = 80.0).battery!!.dcCurve != null)
    }

    @Test
    fun figuresOfAnotherPowertrainAreIgnored() {
        val clio = GarageEntries.manualFuel("clio", "Clio", Powertrain.PETROL, FuelType.SP95_E10, null)
        val v = clio.corrected(usableKwh = 50.0, liters100km = 6.1)
        assertNull(v.battery)
        assertEquals(Sourced.manual(6.1), v.fuel!!.consumptionL100km)
    }
}
