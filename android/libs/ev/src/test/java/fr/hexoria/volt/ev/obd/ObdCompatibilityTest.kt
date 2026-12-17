package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.ObdOwnership
import fr.hexoria.volt.ev.garage.Powertrain
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdCompatibilityTest {
    private fun ev(id: String, make: String, model: String, year: Int?) =
        GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020, id).copy(
            name = "$make $model",
            make = make,
            model = model,
            year = year,
            catalogId = "openev:$id",
        )

    private val e208 = ev("e208", "Peugeot", "e-208", 2021)
    private val kona = ev("kona", "Hyundai", "Kona Electric", 2024)
    private val corsa = ev("corsa", "Opel", "Corsa-e", 2021)
    private val zoe = ev("zoe", "Renault", "Zoe", 2021)
    private val unknownYear = ev("e208x", "Peugeot", "E 208", null)

    private fun candidates(v: GarageVehicle) =
        (ObdCompatibility.forVehicle(v) as ObdMatch.Candidates).profiles.map { it.first.id to it.second }

    @Test
    fun everyMakeGoesThroughTheSameFitments() {
        assertEquals(listOf("peugeot-e208-2020" to ObdFit.MODEL), candidates(e208))
        assertEquals(listOf("hyundai-kona-ev-gen2-48" to ObdFit.MODEL), candidates(kona))
        // Same platform as the cars the sources describe: proposed, but only as a partial match.
        assertEquals(listOf("peugeot-e208-2020" to ObdFit.PARTIAL), candidates(corsa))
        // Spelling does not matter, an unknown year makes a model match partial.
        assertTrue(candidates(unknownYear).all { it.second == ObdFit.PARTIAL })
        assertEquals(2, candidates(unknownYear).size)
    }

    @Test
    fun unknownAndThermalCarsAreNeverGivenAProfile() {
        assertSame(ObdMatch.Unsupported, ObdCompatibility.forVehicle(zoe))
        val manual = GarageEntries.manualFuel("clio", "Clio", Powertrain.PETROL, FuelType.SP95_E10, null)
        assertSame(ObdMatch.NotElectric, ObdCompatibility.forVehicle(manual))
        assertSame(ObdMatch.Unsupported, ObdCompatibility.forVehicle(zoe.copy(make = null, model = null)))
    }

    @Test
    fun anAssociationIsReportedWithItsFitAndEvidence() {
        val partial = ObdCompatibility.forVehicle(corsa.copy(obdProfileId = "peugeot-e208-2020"))
        assertEquals(
            ObdMatch.Associated(ObdProfiles.PEUGEOT_E208_2020, ObdFit.PARTIAL, ObdSupportLevel.SIMULATED),
            partial,
        )
        // A driver may associate a profile with a car it does not list; VoltNav says so instead of refusing.
        val forced = ObdCompatibility.forVehicle(zoe.copy(obdProfileId = "hyundai-kona-ev-gen1"))
        assertEquals(ObdFit.NONE, (forced as ObdMatch.Associated).fit)
    }

    @Test
    fun noProfileIsClaimedPhysicallyTestedBeforeAnyRoadTest() {
        val levels = ObdProfiles.ALL.associate { it.id to ObdCompatibility.level(it) }
        assertTrue(levels.values.none { it == ObdSupportLevel.PHYSICALLY_TESTED })
        assertEquals(ObdSupportLevel.SIMULATED, levels["peugeot-e208-2020"])
        assertEquals(ObdSupportLevel.THEORETICAL, levels["peugeot-e208-2023"])
        assertEquals(ObdSupportLevel.THEORETICAL, levels["hyundai-kona-ev-gen2-48"])
    }

    @Test
    fun legacyLabSetupIsMigratedOnlyWhenUnambiguous() {
        val profileCar = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
        val fromProfile = ObdCompatibility.migrate(Garage().put(profileCar), "peugeot-e208-2020")
        assertEquals("peugeot-e208-2020", fromProfile.vehicles.single().obdProfileId)

        val fromCatalogue = ObdCompatibility.migrate(Garage().put(kona), "hyundai-kona-ev-gen2-48")
        assertEquals("hyundai-kona-ev-gen2-48", fromCatalogue.vehicles.single().obdProfileId)

        // Two cars the profile fits, a partial match, a car of another make: the driver decides.
        val two = Garage().put(e208).put(e208.copy(id = "second"))
        assertSame(two, ObdCompatibility.migrate(two, "peugeot-e208-2020"))
        assertNull(ObdCompatibility.migrate(Garage().put(corsa), "peugeot-e208-2020").vehicles.single().obdProfileId)
        val zoeGarage = Garage().put(zoe)
        assertSame(zoeGarage, ObdCompatibility.migrate(zoeGarage, "peugeot-e208-2020"))
        assertSame(zoeGarage, ObdCompatibility.migrate(zoeGarage, null))
        // Migrated: the adapter is read for that car, never for the others.
        val migrated = ObdCompatibility.migrate(Garage().put(kona).put(zoe), "hyundai-kona-ev-gen2-48")
        assertTrue(ObdOwnership.mayRead(migrated.vehicle("kona"), "AA", "hyundai-kona-ev-gen2-48"))
        assertFalse(ObdOwnership.mayRead(migrated.vehicle("zoe"), "AA", "hyundai-kona-ev-gen2-48"))
    }

    @Test
    fun associationSurvivesTheGarageFile() {
        val garage = Garage().put(kona.copy(obdProfileId = "hyundai-kona-ev-gen2-48"))
        assertEquals(garage, GarageFile.parse(GarageFile.toJson(garage)))
        assertNull(GarageFile.parse(GarageFile.toJson(Garage().put(zoe))).vehicles.single().obdProfileId)
    }

    @Test
    fun compatibilityMatrixListsEveryProfile() {
        val doc = File("../../../docs/volt/OBD2_COMPATIBILITY.md").readText()
        ObdProfiles.ALL.forEach { assertTrue("${it.id} missing from OBD2_COMPATIBILITY.md", "`${it.id}`" in doc) }
        assertFalse(doc.contains("universel", ignoreCase = true) && !doc.contains("jamais universelle"))
    }
}
