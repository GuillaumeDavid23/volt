package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.GaugeTrip
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.feedback.TripFeedback
import fr.hexoria.volt.ev.feedback.TripFeedbackFile
import fr.hexoria.volt.ev.feedback.TripRating
import fr.hexoria.volt.ev.feedback.TripTopic
import fr.hexoria.volt.ev.garage.BatterySpec
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelTank
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.ManualLevels
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.obd.EnergyCheck
import fr.hexoria.volt.ev.obd.ObdApproval
import fr.hexoria.volt.ev.onboarding.FirstRunState
import fr.hexoria.volt.ev.onboarding.FirstRunStep
import fr.hexoria.volt.ev.packs.OfflineJob
import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.PlaceShortcutCodec
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.LearnedFuel
import fr.hexoria.volt.ev.routing.AvoidAreasFile
import fr.hexoria.volt.ev.routing.AvoidZone
import fr.hexoria.volt.ev.routing.VehicleSize
import fr.hexoria.volt.ev.routing.VehicleSizeFile
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.UserProfile
import fr.hexoria.volt.ev.trip.ChargeDeparture
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.DriverChoices
import fr.hexoria.volt.ev.trip.LevelWatch
import fr.hexoria.volt.ev.trip.OnSiteCharge
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An update never loses what a driver saved. Each folder of resources/saved-data holds the files as one delivered
 * version wrote them, for the same invented driver ([today]): every later version must read the same thing in them.
 *
 * A format changes: keep the old folders, and add one for the new version with VOLT_WRITE_SAVED_DATA=<folder>. Never
 * edit nor delete a file of a delivered version: phones still hold it.
 */
class SavedDataTest {
    /** What the driver saved, written in today's format, and how today's app reads a file then writes it again. */
    private class Format(val text: String, val reread: (String) -> String?)

    private val electric = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020).copy(
        id = "electric",
        name = "Ma « 208 » \"bleue\"",
        year = 2020,
        obdAdapter = "11:22:33:44:55:66",
        heater = HeaterKind.HEAT_PUMP,
        learned = LearnedConsumption(factor = 1.08, trips = 3, km = 212.5, measured = true),
        tollClass = Sourced.manual(TollClass.CLASS_1),
        tariffs = EnergyTariffs(Sourced(0.2516, Provenance.ESTIMATED, "tarif", T), Sourced.manual(0.2068), 0.8),
        chargeChoice = ChargeChoicePrefs(
            ChargeStrategy.ECONOMY,
            preferredNetworks = setOf("Réseau A"),
            subscriptions = mapOf("Réseau B" to 0.35),
            maxDetourMin = 8.0,
            arrivalReservePercent = 15.0,
            strictReserve = true,
        ),
        gauge = GaugeBehaviour(listOf(GaugeTrip(-0.4, 0.46, 1.0, 95.0))),
    )
    private val hybrid = GarageVehicle(
        id = "hybrid",
        name = "Familiale",
        powertrain = Powertrain.PLUG_IN_HYBRID,
        battery = BatterySpec(Sourced.manual(13.0)),
        fuel = FuelSpec(FuelType.SP95_E10, Sourced.manual(45.0), Sourced.manual(5.9), HybridKind.FULL),
        size = VehicleSize(heightCm = 170, weightKg = 1900, trailer = true),
        learnedFuel = LearnedFuel(listOf(FuelSample(300.0, 21.5, 20.0))),
    )
    private val trip = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(45.5, 3.5, "Arrivée"),
        stops = listOf(
            SavedStop(48.5, 3.1, "Borne 1", "FR*ONE", passed = true),
            SavedStop(47.0, 3.2, "Borne 2", "FR*TWO", detail = "Recharge"),
        ),
        vehicleId = "electric",
        routing = "car;tolls;fast",
        lastLat = 48.0,
        lastLon = 3.15,
        socPercent = 61.5,
        socOrigin = DataOrigin.MEASURED,
        socTimeMs = T,
        remainingKm = 280.5,
        remainingS = 9_900.0,
        lastActivityMs = T + 60_000,
        pinnedIds = listOf("FR*TWO"),
        excludedIds = listOf("FR*OLD"),
        tripId = "trip-1",
    )
    private val choices = DriverChoices().apply {
        forDestination("45.50000,3.50000", null, T, 50.0 to 3.0)
        replaced("FR*OLD", "FR*TWO")
    }
    private val levels = ManualLevels.EMPTY
        .leave("electric", BatteryState(72.0, T, DataOrigin.MANUAL, validUntilMs = T + 3_600_000))
        .leave("hybrid", BatteryState(40.0, T, DataOrigin.ESTIMATED, uncertaintyPoints = 2.5, sourceAtMs = T - 1_000))
    private val departure = ChargeDeparture(T).apply {
        onFix(LevelWatch.Fix(T + 60_000, 47.0, 3.2, 0.0), 40.0)
        (1..4).forEach { onFix(LevelWatch.Fix(T + 600_000 + it * 1_000, 47.0, 3.2, 20.0), 39.0) }
    }

    private val today = mapOf(
        "garage" to Format(GarageFile.toJson(Garage().put(electric).put(hybrid).select("hybrid"))) {
            GarageFile.toJson(GarageFile.parse(it))
        },
        "vehicle-size" to Format(VehicleSizeFile.toJson(VehicleSize(280, 210, 600, 3_500, true))) {
            VehicleSizeFile.toJson(VehicleSizeFile.parse(it))
        },
        "avoid-areas" to Format(
            AvoidAreasFile.toJson(
                listOf(AvoidZone("z1", "Travaux", 47.5, 3.3, 800.0, strict = false, expiresAtMs = T)),
            ),
        ) { AvoidAreasFile.toJson(AvoidAreasFile.parse(it)) },
        "trip" to Format(trip.toJson()) { TripSnapshot.parse(it)?.toJson() },
        "place-shortcut" to Format(
            PlaceShortcutCodec.encode(PlaceShortcut(ShortcutKind.HOME, "Chez moi ; portail", 50.0, 3.0)),
        ) { PlaceShortcutCodec.decode(ShortcutKind.HOME, it)?.let(PlaceShortcutCodec::encode) },
        "driver-choices" to Format(choices.encode(T)!!) { saved ->
            DriverChoices().apply { forDestination("45.50000,3.50000", saved, T, 50.0 to 3.0) }.encode(T)
        },
        "destination-stay" to Format(DestinationStay(OnSiteCharge.YES, 7.4, 90, true).encode()) {
            DestinationStay.decode(it)?.encode()
        },
        "charge-departure" to Format(departure.encode()) { ChargeDeparture.decode(it, T).encode() },
        "level-watch" to Format(LevelWatch.decode("$T;47.00000;3.20000;${T + 5}").encode()) {
            LevelWatch.decode(it).encode()
        },
        "levels" to Format(levels.encode(T)) { ManualLevels.decode(it).encode(T) },
        "fuel-tank" to Format(
            FuelTank(30.0, Provenance.MANUAL, T, 4.5, 80.0, FuelTank.SinceFull(12_000.0, 80.0, 4.4, 0.0)).encode(),
        ) { FuelTank.decode(it).encode() },
        "obd-approval" to Format(ObdApproval("profile-1", "11:22:33:44:55:66", T, listOf(35, 80)).encode()) {
            ObdApproval.decode(it)?.encode()
        },
        "obd-energy" to
            Format(EnergyCheck("profile-1", "11:22:33:44:55:66").with(80.0, 36.1).with(35.0, 15.9).encode()) {
                EnergyCheck.decode(it)?.encode()
            },
        "first-run" to Format(
            FirstRunState(FirstRunStep.MAPS, setOf(FirstRunStep.WELCOME, FirstRunStep.VEHICLE)).encode(),
        ) { FirstRunState.decode(it).encode() },
        "offline-job" to
            Format(OfflineJob(linkedMapOf("Region_A" to 1_000L, "Region B" to 2_000L), setOf("Region B")).encode()) {
                OfflineJob.decode(it)?.encode()
            },
        "user-profile" to Format(
            UserProfile(
                "u-1",
                "Zoé",
                null,
                tester = true,
                telemetry = false,
                Suspension(T, "r", "m", "a", null),
            ).encode(),
        ) { UserProfile.decode(it)?.encode() },
        "tester-profile" to Format(TesterProfile("Zoé", "alpha", setOf(30_514_048L), emptyList()).encode()) {
            TesterProfile.decode(it)?.encode()
        },
        "trip-feedback" to Format(
            TripFeedbackFile.line(
                TripFeedback(
                    T,
                    65,
                    80.5,
                    "electric",
                    TripRating.MIXED,
                    setOf(TripTopic.BATTERY),
                    "Trop \"prudent\"",
                    1,
                ),
            ),
        ) { line -> TripFeedbackFile.parse(line)?.let(TripFeedbackFile::line) },
    )

    @Test
    fun everyDeliveredVersionIsReadWithoutLoss() {
        System.getenv("VOLT_WRITE_SAVED_DATA")?.let { folder ->
            today.forEach { (name, f) -> File(File(folder).apply { mkdirs() }, "$name.txt").writeText(f.text) }
        }
        val versions = File(javaClass.getResource("/saved-data")!!.toURI()).listFiles()!!.sorted()
        assertTrue(versions.isNotEmpty())
        for (version in versions) {
            val files = version.listFiles()!!.associate { it.nameWithoutExtension to it.readText() }
            assertEquals(
                "a file of ${version.name} has no reader any more",
                emptySet<String>(),
                files.keys - today.keys,
            )
            files.forEach { (name, text) ->
                val f = today.getValue(name)
                assertEquals("$name saved by ${version.name}", f.text, f.reread(text))
            }
        }
        val saved = versions.flatMap { it.list()!!.toList() }.map { it.removeSuffix(".txt") }.toSet()
        assertEquals("formats never recorded", emptySet<String>(), today.keys - saved)
    }

    /** The files above are not merely stable texts: they give back the driver's own values. */
    @Test
    fun theValuesAreTheDriversOwn() {
        val garage = GarageFile.parse(today.getValue("garage").text)
        assertEquals("hybrid", garage.selectedId)
        assertEquals(hybrid, garage.vehicle("hybrid"))
        assertEquals(electric.chargeChoice, garage.vehicle("electric")!!.chargeChoice)
        assertEquals(electric.learned.factor, garage.vehicle("electric")!!.learned.factor, 1e-9)
        assertEquals(trip, TripSnapshot.parse(today.getValue("trip").text))
        val back = ManualLevels.decode(today.getValue("levels").text)
        assertEquals(72.0, back.levelOf("electric", T)!!.socPercent, 1e-9)
        assertTrue(back.levelOf("hybrid", T)!!.estimated)
        assertEquals(setOf("Region_A"), OfflineJob.decode(today.getValue("offline-job").text)!!.active)
    }

    private companion object {
        /** An arbitrary moment, no real trip. */
        const val T = 1_800_000_000_000L
    }
}
