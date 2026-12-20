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

    private fun manifest(
        sourceDate: String = "2026-12-18",
        schema: Long = 1,
        url: String = "https://volt.hexoria.fr/packs/addresses-FR-80-62.sqlite.gz",
        extra: String = "",
    ) = """
        {"schema": 1, "issued_at": "2026-12-20T15:00:00Z", "packs": [
          {"kind": "addresses", "region": "FR-80-62", "schema": $schema, "source_date": "$sourceDate",
           "generated": "2026-12-20T15:01:03+00:00", "url": "$url",
           "size": ${gz.size}, "sha256": "${sha(gz)}",
           "installed_size": ${content.size}, "installed_sha256": "${sha(content)}"}
          $extra
        ]}
    """.trimIndent()

    private fun entry() = DataPackManifest.parse(manifest()).packs.single()

    @Test
    fun parsesAndKeepsBatchDateApartFromBuildDate() {
        val e = entry()
        assertEquals(DataPackKind.ADDRESSES, e.kind)
        assertEquals("2026-12-18", e.sourceDate)
        assertEquals("addresses-FR-80-62.sqlite", e.fileName)
    }

    @Test
    fun refusesPlainHttpAndSkipsUnknownKinds() {
        assertThrows { DataPackManifest.parse(manifest(url = "http://volt.hexoria.fr/x.gz")) }
        val more = """, {"kind": "traffic", "region": "FR", "url": "https://x"}"""
        assertEquals(1, DataPackManifest.parse(manifest(extra = more)).packs.size)
    }

    @Test
    fun planCoversVersionsSpaceAndNetwork() {
        val m = DataPackManifest.parse(manifest())
        val regions = setOf("FR-80-62")
        val big = 10L shl 30
        fun plan(installed: List<InstalledDataPack> = emptyList(), free: Long = big, metered: Boolean = false) =
            DataPackPlan.plan(m, regions, installed, DataPackDevice(free, metered, wifiOnly = true)).single()

        assertTrue(plan() is DataPackAction.Download)
        val old = InstalledDataPack(DataPackKind.ADDRESSES, "FR-80-62", "2026-11-01")
        assertEquals(old, (plan(listOf(old)) as DataPackAction.Download).replaces)
        assertTrue(plan(listOf(old.copy(sourceDate = "2026-12-18"))) is DataPackAction.UpToDate)
        assertTrue(plan(listOf(old.copy(sourceDate = "2027-01-02"))) is DataPackAction.OlderThanInstalled)
        assertTrue(plan(metered = true) is DataPackAction.WaitingForWifi)
        assertTrue(plan(free = DataPackPlan.RESERVE_BYTES) is DataPackAction.NotEnoughSpace)
        assertTrue(DataPackPlan.plan(m, setOf("FR-59"), emptyList(), DataPackDevice(big, false, true)).isEmpty())
        val newer = DataPackManifest.parse(manifest(schema = 2))
        assertTrue(
            DataPackPlan.plan(
                newer,
                regions,
                emptyList(),
                DataPackDevice(big, false, true),
            ).single() is DataPackAction.NeedsAppUpdate,
        )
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
