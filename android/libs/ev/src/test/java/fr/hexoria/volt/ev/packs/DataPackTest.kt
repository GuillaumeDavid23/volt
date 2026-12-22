package fr.hexoria.volt.ev.packs

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataPackTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val content = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private val gz = ByteArrayOutputStream().also { b -> GZIPOutputStream(b).use { it.write(content) } }.toByteArray()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") {
        "%02x".format(it)
    }

    private fun file(
        id: String = "addresses/FR-80",
        schema: Long = 1,
        url: String = "https://volt.hexoria.fr/packs/FR/addresses/addresses-FR-80-2026-12-18.sqlite.gz",
        mwm: String = "\"France_Picardy_Somme\"",
        kind: String = "addresses",
    ) = """
        {"id": "$id", "kind": "$kind", "zones": ["FR-80"], "mwm": [$mwm],
         "format": "sqlite", "format_schema": $schema, "version": "2026-12-18", "source_date": "2026-12-18",
         "generated": "2026-12-20T15:01:03Z", "url": "$url", "compression": "gzip",
         "size": ${gz.size}, "sha256": "${sha(gz)}",
         "installed_size": ${content.size}, "installed_sha256": "${sha(content)}",
         "license": "etalab-2.0", "attribution": "Base Adresse Nationale"}
    """.trimIndent()

    private fun manifest(vararg files: String = arrayOf(file())) =
        """{"schema": 2, "country": "FR", "issued_at": "2026-12-20T15:00:00Z", "files": [${files.joinToString()}]}"""

    private fun entry() = DataPackManifest.parse(manifest()).files.single()

    @Test
    fun parsesAndKeepsBatchDateApartFromBuildDate() {
        val e = entry()
        assertEquals(DataPackKind.ADDRESSES, e.kind)
        assertEquals("2026-12-18", e.sourceDate)
        assertEquals(listOf("France_Picardy_Somme"), e.mwm)
        assertEquals("addresses-FR-80.sqlite", e.fileName)
    }

    @Test
    fun refusesPlainHttpDuplicatesAndFilesWithoutRegionAndSkipsUnknownKinds() {
        assertThrows { DataPackManifest.parse(manifest(file(url = "http://volt.hexoria.fr/x.gz"))) }
        val local = manifest(file(url = "http://10.0.2.2:8788/x.gz"))
        assertThrows { DataPackManifest.parse(local) }
        assertEquals(1, DataPackManifest.parse(local, allowTestHost = true).files.size)
        assertThrows { DataPackManifest.parse(manifest(file(url = "http://evil.example/x.gz")), allowTestHost = true) }
        assertThrows { DataPackManifest.parse(manifest(file(), file())) }
        assertThrows { DataPackManifest.parse(manifest(file(mwm = ""))) }
        assertThrows { DataPackManifest.parse(manifest(file(id = "places/FR-80"))) }
        val traffic = file(id = "traffic/FR-80", kind = "traffic")
        assertEquals(1, DataPackManifest.parse(manifest(file(), traffic)).files.size)
    }

    @Test
    fun catalogPointsToTheMapsAndTheCountryManifests() {
        val h = sha(gz)
        val c = DataCatalog.parse(
            """{"schema": 2, "issued_at": "2026-12-21T09:00:00Z",
               "maps": {"version": 261220, "source_date": "2026-12-19",
                        "countries": {"url": "https://volt.hexoria.fr/maps/261220/countries.json", "sha256": "$h"}},
               "packs": [{"country": "FR", "mwm_roots": ["France"], "url": "https://volt.hexoria.fr/packs/FR/manifest.json",
                          "sha256": "$h", "size": 41200}]}""",
        )
        assertEquals(261220L, c.maps?.version)
        assertEquals("FR", c.packs.single().country)
        assertEquals(1, c.manifestsFor(setOf("France_Picardy_Somme", "Belgium_Hainaut")).size)
        assertTrue(c.manifestsFor(setOf("Francentral_X", "World")).isEmpty())
        assertThrows {
            DataCatalog.parse(
                """{"schema": 2, "issued_at": "x", "maps": {"version": 2026122, "source_date": "x",
                "countries": {"url": "https://a", "sha256": "$h"}}, "packs": []}""",
            )
        }
    }

    @Test
    fun aFileSharedByTwoRegionsOrTwoManifestsIsPlannedOnce() {
        val both =
            file(
                id = "addresses/FR-80+FR-62",
                mwm = "\"France_Picardy_Somme\", \"France_Nord-Pas-de-Calais_Pas-de-Calais\"",
            )
        val m = DataPackManifest.parse(manifest(both))
        val regions = setOf("France_Picardy_Somme", "France_Nord-Pas-de-Calais_Pas-de-Calais")
        val actions = DataPackPlan.plan(listOf(m, m), regions, emptyList(), DataPackDevice(10L shl 30, false, true))
        assertEquals(1, actions.size)
        val installed =
            listOf(InstalledDataPack("addresses/FR-80+FR-62", "2026-12-18"), InstalledDataPack("places/X", "1"))
        assertEquals(installed.take(1), DataPackPlan.unused(listOf(m), setOf("France_Picardy_Aisne"), installed))
        assertTrue(DataPackPlan.unused(listOf(m), setOf("France_Picardy_Somme"), installed).isEmpty())
    }

    @Test
    fun theOsmCompanionComesAndGoesWithItsPlacesPack() {
        val core = file(id = "places/FR-80", kind = "places", schema = 2)
        val osm = file(id = "places-osm/FR-80", kind = "places-osm", schema = 2)
            .replace("\"license\"", "\"requires\": [\"places/FR-80\"], \"license\"")
        val somme = setOf("France_Picardy_Somme")
        val device = DataPackDevice(10L shl 30, false, true)
        val both = DataPackManifest.parse(manifest(core, osm))
        assertEquals(listOf("places/FR-80"), both.files.last().requires)
        assertEquals(
            listOf("places/FR-80", "places-osm/FR-80"),
            DataPackPlan.plan(listOf(both), somme, emptyList(), device).map {
                assertTrue(it is DataPackAction.Download)
                it.entry.id
            },
        )
        // Without its core file in the manifest, the companion is neither downloaded nor kept.
        val alone = DataPackManifest.parse(manifest(osm))
        assertTrue(DataPackPlan.plan(listOf(alone), somme, emptyList(), device).isEmpty())
        val installed = listOf(InstalledDataPack("places-osm/FR-80", "2026-12-18"))
        assertEquals(installed, DataPackPlan.unused(listOf(alone), somme, installed))
    }

    @Test
    fun theNationalIndexIsUpdatedForAnyRegionOfItsCountryAndNeverReplacedByAnOlderBundledCopy() {
        val index = file(
            id = "places-index/FR",
            kind = "places-index",
            mwm = "\"France_Picardy_Somme\", \"France_Upper Normandy\"",
        ).replace("\"zones\": [\"FR-80\"]", "\"zones\": [\"FR\"]")
        val m = DataPackManifest.parse(manifest(index))
        assertEquals(DataPackKind.PLACES_INDEX, m.files.single().kind)
        assertEquals("places-index-FR.sqlite", m.files.single().fileName)
        assertEquals("places-index/FR", InstalledDataPack.idOf("places-index", "FR"))
        val device = DataPackDevice(10L shl 30, false, true)
        val older = listOf(InstalledDataPack("places-index/FR", "2026-12-01"))
        val plan = DataPackPlan.plan(listOf(m), setOf("France_Upper Normandy"), older, device)
        assertTrue(plan.single() is DataPackAction.Download)

        assertTrue(BundledPack.shouldInstall(null, "2026-12-20"))
        assertTrue(BundledPack.shouldInstall("2026-12-01", "2026-12-20"))
        assertFalse(BundledPack.shouldInstall("2026-12-20", "2026-12-20"))
        // A newer index downloaded since the APK was built stays.
        assertFalse(BundledPack.shouldInstall("2027-01-15", "2026-12-20"))
    }

    @Test
    fun installedPacksGetTheIdOfTheManifest() {
        assertEquals("addresses/FR-80+FR-62", InstalledDataPack.idOf("addresses", "FR-80-62"))
        assertEquals("places/FR-80", InstalledDataPack.idOf("places", "FR-80"))
        assertEquals("places/BE-WHT", InstalledDataPack.idOf("places", "BE-WHT"))
    }

    @Test
    fun planCoversVersionsSpaceAndNetwork() {
        val m = listOf(DataPackManifest.parse(manifest()))
        val regions = setOf("France_Picardy_Somme")
        val big = 10L shl 30
        fun plan(installed: List<InstalledDataPack> = emptyList(), free: Long = big, metered: Boolean = false) =
            DataPackPlan.plan(m, regions, installed, DataPackDevice(free, metered, wifiOnly = true)).single()

        assertTrue(plan() is DataPackAction.Download)
        val old = InstalledDataPack("addresses/FR-80", "2026-11-01")
        assertEquals(old, (plan(listOf(old)) as DataPackAction.Download).replaces)
        assertTrue(plan(listOf(old.copy(version = "2026-12-18"))) is DataPackAction.UpToDate)
        assertTrue(plan(listOf(old.copy(version = "2027-01-02"))) is DataPackAction.OlderThanInstalled)
        assertTrue(plan(metered = true) is DataPackAction.WaitingForWifi)
        assertTrue(plan(free = DataPackPlan.RESERVE_BYTES) is DataPackAction.NotEnoughSpace)
        assertTrue(
            DataPackPlan.plan(m, setOf("France_Nord_Nord"), emptyList(), DataPackDevice(big, false, true)).isEmpty(),
        )
        val newer = listOf(DataPackManifest.parse(manifest(file(schema = 2))))
        val device = DataPackDevice(big, false, true)
        assertTrue(DataPackPlan.plan(newer, regions, emptyList(), device).single() is DataPackAction.NeedsAppUpdate)
    }

    private class Server(val data: ByteArray, val cutAt: Int? = null, val honoursRange: Boolean = true) :
        DataPackInstaller.Opener {
        val requests = mutableListOf<Long>()

        override fun open(url: String, from: Long): DataPackInstaller.Download {
            requests += from
            val start = if (honoursRange) from.toInt() else 0
            val end = cutAt?.coerceAtLeast(start) ?: data.size
            return DataPackInstaller.Download(ByteArrayInputStream(data, start, end - start), start.toLong())
        }
    }

    @Test
    fun interruptedDownloadResumesAndInstalls() {
        val dir = tmp.newFolder("packs")
        val installer = DataPackInstaller(dir, { true })
        val e = entry()
        assertThrows { installer.install(e, Server(gz, cutAt = gz.size / 2)) }
        assertEquals(gz.size / 2L, installer.partFile(e).length())
        val server = Server(gz)
        val file = installer.install(e, server)
        assertEquals(listOf(gz.size / 2L), server.requests)
        assertArrayEquals(content, file.readBytes())
        assertFalse(installer.partFile(e).exists())
    }

    @Test
    fun serverIgnoringTheRangeRestartsFromZero() {
        val dir = tmp.newFolder("packs")
        val installer = DataPackInstaller(dir, { true })
        val e = entry()
        assertThrows { installer.install(e, Server(gz, cutAt = 1000)) }
        assertArrayEquals(content, installer.install(e, Server(gz, honoursRange = false)).readBytes())
    }

    @Test
    fun anyFailureKeepsThePreviousPack() {
        val dir = tmp.newFolder("packs")
        val e = entry()
        val previous = File(dir, e.fileName).apply { writeText("previous pack") }
        val corrupt = gz.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        val failures = listOf<Pair<DataPackInstaller, DataPackInstaller.Opener>>(
            DataPackInstaller(dir, { true }) to Server(corrupt),
            DataPackInstaller(dir, { false }) to Server(gz),
            DataPackInstaller(dir, { true }, rename = { _, _ -> false }) to Server(gz),
        )
        for ((installer, server) in failures) {
            assertThrows { installer.install(e, server) }
            assertEquals("previous pack", previous.readText())
            assertFalse(File(dir, e.fileName + ".tmp").exists())
        }
        // A cancel before the rename changes nothing either.
        assertThrows { DataPackInstaller(dir, { true }).install(e, Server(gz)) { true } }
        assertEquals("previous pack", previous.readText())
    }

    private fun assertThrows(block: () -> Any?) {
        try {
            block()
            fail("expected a failure")
        } catch (_: IOException) {
        } catch (_: IllegalArgumentException) {
        }
    }
}
