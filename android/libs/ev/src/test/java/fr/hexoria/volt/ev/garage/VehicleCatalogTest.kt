package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleCatalogTest {
    private val json = """
        {"version":1,"generated":"2026-12-16",
         "sources":[{"id":"openev","name":"OpenEV Data","url":"https://example.org","licence":"CDLA-Permissive-2.0"}],
         "entries":[
          {"id":"openev:renault/5_e_tech/2024/r5","make":"Renault","model":"5 E-Tech","year":2024,"variant":"52 kWh",
           "powertrain":"ELECTRIC","kind":"CAR","usableKwh":52.0,"maxAcKw":11.0,"maxDcKw":100,"wltpKm":410,
           "massKg":1450,"heightMm":1498,"source":"openev"},
          {"id":"ademe:clio","make":"Renault","model":"Clio","variant":"CLIO (91ch)","powertrain":"PETROL",
           "fuel":"SP95_E10","kind":"CAR","liters100km":6.4,"massKg":1126,"source":"ademe"},
          {"id":"ademe:broken","make":"X","model":"Y","powertrain":"STEAM","source":"ademe"}
         ]}
    """.trimIndent()

    private val catalog = VehicleCatalog.parse(json)

    @Test
    fun brokenEntriesAreSkippedAndAttributionsKept() {
        assertEquals(2, catalog.entries.size)
        assertEquals(
            listOf(CatalogSource("OpenEV Data", "CDLA-Permissive-2.0", "https://example.org")),
            catalog.sources,
        )
    }

    @Test
    fun otherVersionOrGarbageGivesAnEmptyCatalog() {
        assertTrue(VehicleCatalog.parse("""{"version":2,"entries":[]}""").entries.isEmpty())
        assertTrue(VehicleCatalog.parse("not json").entries.isEmpty())
    }

    @Test
    fun searchIgnoresCaseAccentsAndDashes() {
        assertEquals("ademe:clio", (catalog.search("clio").single() as CatalogChoice.Open).entry.id)
        assertEquals(1, catalog.search("RENAULT 5 é-tech").size)
        assertEquals(1, catalog.search("5etech").size)
        assertTrue(catalog.search("tesla").none { it is CatalogChoice.Open })
    }

    /** Seen on an emulator: the keyboard wrote "Kong 2024" for "kona 2024" and the car was "not found". */
    @Test
    fun aNameChangedByTheKeyboardStillFindsTheCar() {
        val file = File("../../app/src/main/assets/volt/${VehicleCatalog.FILE_NAME}")
        val shipped = VehicleCatalog.parse(file.readText())
        val konas = shipped.search("kona 2024")
        assertTrue(konas.isNotEmpty())
        assertTrue(shipped.search("Kong 2024").containsAll(konas))
        assertEquals(catalog.search("clio"), catalog.search("Cloio"))
        assertEquals(catalog.search("renault"), catalog.search("renaut"))
    }

    /** Seen on an emulator: « kona 2026 » found nothing, the car being listed as « 2023+ » or « 2025 to 2026 ». */
    @Test
    fun aYearTheCarWasSoldInFindsIt() {
        val file = File("../../app/src/main/assets/volt/${VehicleCatalog.FILE_NAME}")
        val shipped = VehicleCatalog.parse(file.readText())
        val batteries = shipped.search("kona 2026").map {
            VehicleChooser.vehicle(it, "k", 2026).battery?.usableKwh?.value
        }
        assertEquals(setOf(48.4, 65.4), batteries.toSet())
        assertTrue(shipped.search("e208 2021").contains(CatalogChoice.Curated(VehicleProfile.PEUGEOT_E208_2020)))
        assertTrue(!shipped.search("e208 2021").contains(CatalogChoice.Curated(VehicleProfile.PEUGEOT_E208_2023)))
        assertTrue(shipped.search("kona 2031").none { it is CatalogChoice.Open })
    }

    @Test
    fun aWrongLetterIsOnlyAcceptedInLongWordsAndWhenNothingMatches() {
        assertTrue(catalog.search("clia").all { (it as CatalogChoice.Open).entry.id == "ademe:clio" })
        assertTrue(catalog.search("cl1o").isEmpty()) // digits are never guessed
        assertTrue(catalog.search("clxx").isEmpty())
        assertTrue(!VehicleCatalog.oneLetterApart("208", "308"))
        assertTrue(!VehicleCatalog.oneLetterApart("clio", "clio"))
        assertTrue(!VehicleCatalog.oneLetterApart("bmw", "bm"))
    }

    @Test
    fun voltNavProfilesComeFirst() {
        val hits = catalog.search("e208")
        assertTrue(hits.isNotEmpty() && hits.all { it is CatalogChoice.Curated })
        assertEquals(VehicleProfile.ALL.size, catalog.search("").size)
    }

    @Test
    fun electricEntryBecomesAProviderVehicleWithEstimatedConsumptionAndCurve() {
        val entry = catalog.entries.first { it.powertrain == Powertrain.ELECTRIC }
        val v = VehicleCatalog.toVehicle(entry, "r5")
        val b = v.battery!!
        assertEquals("Renault 5 E-Tech (2024)", v.name)
        assertEquals(Provenance.PROVIDER, b.usableKwh!!.provenance)
        assertEquals(Provenance.ESTIMATED, b.consumptionWhKm!!.provenance)
        assertEquals(152.0, b.consumptionWhKm!!.value, 0.0) // 52 kWh / 410 km x 1.2
        assertNull(b.dcCurve)
        assertEquals(Provenance.ESTIMATED, b.planningCurve()!!.provenance)
        assertEquals(150, v.size.heightCm)
        assertTrue(v.toEnergyProfile() != null)
    }

    @Test
    fun combustionEntryHasFuelButNoBattery() {
        val v = VehicleCatalog.toVehicle(catalog.entries.first { it.id == "ademe:clio" }, "clio")
        assertNull(v.battery)
        assertEquals(FuelType.SP95_E10, v.fuel!!.fuel)
        assertEquals(6.4, v.fuel!!.consumptionL100km!!.value, 0.0)
        assertNull(v.toEnergyProfile())
    }

    @Test
    fun shippedCatalogParsesCompletelyAndFindsCommonCars() {
        val file = File("../../app/src/main/assets/volt/${VehicleCatalog.FILE_NAME}")
        val text = file.readText()
        val lines = Regex("\"source\":").findAll(text).count()
        val shipped = VehicleCatalog.parse(text)
        assertEquals("every entry of the shipped file must parse", lines, shipped.entries.size)
        assertTrue(shipped.search("kona electric").isNotEmpty())
        assertTrue(shipped.search("clio").any { (it as? CatalogChoice.Open)?.entry?.powertrain == Powertrain.HYBRID })
        // Every electric entry yields a vehicle the planner can use (missing figures get cautious estimates).
        val electric = shipped.entries.filter { it.powertrain == Powertrain.ELECTRIC }
        val usable = electric.count { VehicleCatalog.toVehicle(it, "x").toEnergyProfile() != null }
        assertEquals(electric.size, usable)
    }

    /** Nobody publishes its capacity: worked out from two official figures and said to be an estimate. */
    @Test
    fun aPlugInHybridGetsAnEstimatedCapacityOnlyFromPublishedFigures() {
        fun vehicle(range: String) = VehicleCatalog.parse(
            """{"version":1,"entries":[{"id":"ademe:p","make":"Peugeot","model":"3008","powertrain":"PLUG_IN_HYBRID",
                "fuel":"SP95_E10","liters100km":1.3,"electricWhKm":175,$range"massKg":1763,"source":"ademe"}]}""",
        ).entries.single().let { VehicleCatalog.toVehicle(it, "p") }
        val known = vehicle(""""electricRangeKm":64,""")
        assertEquals(11.2, known.battery!!.usableKwh!!.value, 1e-9)
        assertEquals(Provenance.ESTIMATED, known.battery!!.usableKwh!!.provenance)
        assertTrue(known.batteryProfile()!!.plugInHybrid)
        assertNull("never planned as an electric car", known.toEnergyProfile())
        assertNull(vehicle("").battery!!.usableKwh)
        assertNull(vehicle("").batteryProfile())
    }
}
