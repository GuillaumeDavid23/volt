package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.GaugeTrip
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.LearnedFuel
import fr.hexoria.volt.ev.routing.VehicleSize
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GarageFileTest {
    private val kona = GarageVehicle.fromProfile(VehicleProfile.HYUNDAI_KONA_SX2_48).copy(
        name = "Kona \"famille\"",
        year = 2024,
        obdAdapter = "11:22:33:44:55:66",
        heater = HeaterKind.RESISTIVE,
        learned = LearnedConsumption(factor = 1.08, trips = 3, km = 212.5, measured = true),
        tollClass = Sourced.manual(TollClass.CLASS_1),
        tariffs = EnergyTariffs(
            homeEurPerKwh = Sourced(0.2516, Provenance.ESTIMATED, "tarif réglementé", 1_767_225_600_000),
            homeOffPeakEurPerKwh = Sourced.manual(0.2068),
            offPeakShare = 0.8,
            publicDcEurPerKwh = Sourced.manual(0.49),
        ),
    )
    private val van = GarageVehicle(
        id = "van",
        name = "Fourgon",
        powertrain = Powertrain.PLUG_IN_HYBRID,
        kind = VehicleKind.VAN,
        make = "Marque",
        battery = BatterySpec(Sourced.manual(13.0)),
        fuel = FuelSpec(FuelType.DIESEL, Sourced.manufacturer(60.0, "fiche"), Sourced.manual(7.5)),
        size = VehicleSize(heightCm = 260, weightKg = 3300, trailer = true),
    )

    @Test
    fun roundTripKeepsEveryFieldAndProvenance() {
        val garage = Garage().put(kona).put(van).select("van").copy(askBeforeEachTrip = true)
        val back = GarageFile.parse(GarageFile.toJson(garage))
        assertEquals(
            garage.copy(vehicles = emptyList(), selectedId = null),
            back.copy(vehicles = emptyList(), selectedId = null),
        )
        assertEquals("van", back.selectedId)
        assertEquals(van, back.vehicle("van"))
        val k = back.vehicle(kona.id)!!
        assertEquals(kona, k.copy(battery = kona.battery))
        val b = k.battery!!
        assertEquals(kona.battery!!.usableKwh, b.usableKwh)
        assertEquals(kona.battery!!.consumptionWhKm, b.consumptionWhKm)
        assertEquals(kona.battery!!.connectors, b.connectors)
        assertEquals(kona.battery!!.dcCurve!!.value.points, b.dcCurve!!.value.points)
    }

    @Test
    fun hybridKindAndLearnedFuelRoundTrip() {
        val hybrid = van.copy(
            fuel = van.fuel!!.copy(hybrid = HybridKind.FULL),
            learnedFuel = LearnedFuel(listOf(FuelSample(300.0, 21.5, 20.0), FuelSample(120.0, 8.0, 8.5))),
            gauge = GaugeBehaviour(listOf(GaugeTrip(-0.4, 0.46, 1.0, 95.0))),
        )
        assertEquals(hybrid, GarageFile.parse(GarageFile.toJson(Garage().put(hybrid))).vehicle("van"))
    }

    @Test
    fun aHeaterNotGivenStaysUnset() {
        val back = GarageFile.parse(GarageFile.toJson(Garage().put(van)))
        assertEquals(null, back.vehicle("van")!!.heater)
        assertTrue(!GarageFile.toJson(Garage().put(van)).contains("heater"))
    }

    @Test
    fun chargeChoiceRoundTrips() {
        val choice = ChargeChoicePrefs(
            strategy = ChargeStrategy.ECONOMY,
            secondsPerEuro = 300.0,
            preferredNetworks = setOf("Ionity", "Fastned"),
            avoidedNetworks = setOf("X"),
            subscriptions = mapOf("Ionity" to 0.35),
            maxEurPerKwh = 0.6,
            maxDetourMin = 8.0,
            arrivalReservePercent = 20.0,
            strictReserve = true,
            hideSlow = true,
            favouriteStations = mapOf("FR1" to "Aire \"du Test\"", "FR2" to "Parking"),
        )
        val back = GarageFile.parse(GarageFile.toJson(Garage().put(kona.copy(chargeChoice = choice))))
        assertEquals(choice, back.vehicle(kona.id)!!.chargeChoice)
        val plain = GarageFile.parse(GarageFile.toJson(Garage().put(kona)))
        assertEquals(ChargeChoicePrefs(), plain.vehicle(kona.id)!!.chargeChoice)
    }

    @Test
    fun unreadableOrFutureFilesGiveAnEmptyGarage() {
        assertTrue(GarageFile.parse("not json").vehicles.isEmpty())
        assertTrue(GarageFile.parse("{\"version\":2,\"vehicles\":[]}").vehicles.isEmpty())
    }

    @Test
    fun brokenVehicleIsSkippedAndTheRestIsKept() {
        val json = GarageFile.toJson(Garage().put(van)).replace("\"vehicles\":[", "\"vehicles\":[{\"id\":\"x\"},")
        assertEquals(listOf("van"), GarageFile.parse(json).vehicles.map { it.id })
    }

    @Test
    fun unknownProvenanceIsReadAsUnknownAndNotUsed() {
        val json = GarageFile.toJson(Garage().put(van)).replace("\"p\":\"MANUAL\"", "\"p\":\"FUTURE\"")
        val fuel = GarageFile.parse(json).vehicle("van")!!.fuel!!
        assertEquals(Provenance.UNKNOWN, fuel.consumptionL100km!!.provenance)
    }

    @Test
    fun migrationKeepsTheProfileAndTheTypedSize() {
        val size = VehicleSize(heightCm = 155)
        val garage = GarageFile.migrate(VehicleProfile.PEUGEOT_E208_2023, size)
        assertEquals("peugeot-e208-2023", garage.selectedId)
        assertEquals(size, garage.selected!!.size)
    }

    @Test
    fun writeThenReadFromDisk() {
        val file = Files.createTempDirectory("garage").resolve(GarageFile.FILE_NAME).toFile()
        val garage = Garage().put(van)
        GarageFile.write(file, garage)
        assertEquals(garage, GarageFile.read(file))
    }
}

class GarageMigrationTest {
    @Test
    fun newDriverGetsAnEmptyGarage() {
        assertTrue(GarageMigration.firstGarage(null, usedBefore = false, size = VehicleSize()).vehicles.isEmpty())
    }

    @Test
    fun obdProfileBecomesTheFirstVehicle() {
        val g = GarageMigration.firstGarage(
            VehicleProfile.HYUNDAI_KONA_SX2_48,
            usedBefore = false,
            size = VehicleSize(),
        )
        assertEquals("hyundai-kona-sx2-48", g.selectedId)
    }

    @Test
    fun driverOfTheHistoricalDefaultKeepsItWithTheirSize() {
        val size = VehicleSize(heightCm = 150)
        val g = GarageMigration.firstGarage(null, usedBefore = false, size = size)
        assertEquals("peugeot-e208-2020", g.selectedId)
        assertEquals(size, g.selected!!.size)
        assertEquals("peugeot-e208-2020", GarageMigration.firstGarage(null, true, VehicleSize()).selectedId)
    }
}
