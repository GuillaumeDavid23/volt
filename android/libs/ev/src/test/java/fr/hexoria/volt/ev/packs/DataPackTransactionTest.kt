package fr.hexoria.volt.ev.packs

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A places core and its places-osm layer are switched in together, or not at all (22/12, Guillaume). */
class DataPackTransactionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") {
        "%02x".format(it)
    }

    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }
        .toByteArray()

    private val coreNew = "core 2026-12-22".toByteArray()
    private val layerNew = "layer 2026-12-22".toByteArray()
    private val served = mapOf("places" to gzip(coreNew), "places-osm" to gzip(layerNew))

    private fun entry(kind: String, content: ByteArray) = DataPackEntry(
        id = "$kind/FR-80", kind = DataPackKind.of(kind)!!, zones = listOf("FR-80"),
        mwm = listOf("France_Picardy_Somme"), schema = 2, version = "2026-12-22", sourceDate = "2026-12-16",
        generated = "2026-12-22T07:00:00Z", url = "https://volt.hexoria.fr/packs/FR/$kind/$kind-FR-80.sqlite.gz",
        gzip = true, size = served.getValue(kind).size.toLong(), sha256 = sha(served.getValue(kind)),
        installedSize = content.size.toLong(), installedSha256 = sha(content), license = "x", attribution = "x",
    )

    private val core = entry("places", coreNew)
    private val layer = entry("places-osm", layerNew)
    private val both = listOf(core, layer)

    private class Server(val files: Map<String, ByteArray>, val cutKind: String? = null) : DataPackInstaller.Opener {
        val asked = mutableListOf<String>()

        override fun open(url: String, from: Long): DataPackInstaller.Download {
            val kind = url.substringAfter("/FR/").substringBefore('/')
            val data = files.getValue(kind)
            asked += "$kind from $from"
            val end = if (kind == cutKind) data.size / 2 else data.size
            return DataPackInstaller.Download(ByteArrayInputStream(data, from.toInt(), end - from.toInt()), from)
        }
    }

    private fun folder(withPrevious: Boolean = true): File = tmp.newFolder().also { dir ->
        if (withPrevious) {
            File(dir, core.fileName).writeText("core q3g")
            File(dir, layer.fileName).writeText("layer q3g")
        }
    }

    private fun transaction(
        dir: File,
        free: Long = Long.MAX_VALUE,
        validate: (List<File>) -> Boolean = { true },
        rename: (File, File) -> Boolean = { a, b -> a.renameTo(b) },
    ) = DataPackTransaction(dir, DataPackInstaller(dir, { true }, rename), { free }, validate, rename)

    private fun installed(dir: File) = File(dir, core.fileName).readText() to File(dir, layer.fileName).readText()

    private fun onlyPacksLeft(dir: File, except: String = ".part") = assertEquals(
        setOf(core.fileName, layer.fileName),
        dir.list()!!.filterNot { it.endsWith(".part") || it.endsWith(except) }.toSet(),
    )

    @Test
    fun bothFilesAreSwitchedInAndTheOldOnesRemoved() {
        val dir = folder()
        transaction(dir).install(both, Server(served))
        assertEquals("core 2026-12-22" to "layer 2026-12-22", installed(dir))
        onlyPacksLeft(dir)
    }

    @Test
    fun aFailedDownloadOfTheLayerKeepsTheOldCoreToo() {
        val dir = folder()
        assertThrows { transaction(dir).install(both, Server(served, cutKind = "places-osm")) }
        assertEquals("core q3g" to "layer q3g", installed(dir))
        onlyPacksLeft(dir, except = ".staged")
        // Restarted (emulator, 23/12: the core was received twice): the layer goes on, the core is not asked again.
        transaction(dir).recover()
        val half = served.getValue("places-osm").size / 2
        assertEquals(served.getValue("places-osm").size - half.toLong(), transaction(dir).remainingDownload(both))
        val server = Server(served)
        transaction(dir).install(both, server)
        assertEquals(listOf("places-osm from $half"), server.asked)
        assertEquals("core 2026-12-22" to "layer 2026-12-22", installed(dir))
        onlyPacksLeft(dir)
    }

    @Test
    fun aStagedFileIsCheckedBeforeItIsUsedAndForgottenAfterAWeek() {
        val dir = folder()
        val staged = File(dir, core.fileName + ".staged")
        staged.writeBytes(ByteArray(coreNew.size)) // right size, wrong content
        transaction(dir).install(both, Server(served))
        assertEquals("core 2026-12-22" to "layer 2026-12-22", installed(dir))
        onlyPacksLeft(dir)

        staged.writeText("other")
        transaction(dir).recover()
        assertTrue(staged.exists())
        staged.setLastModified(System.currentTimeMillis() - 8 * 24 * 3600_000L)
        transaction(dir).recover()
        assertFalse(staged.exists())
    }

    @Test
    fun notEnoughSpaceIsRefusedBeforeAnyDownload() {
        val dir = folder()
        val t = transaction(dir, free = 10)
        try {
            t.install(both, Server(served))
            fail("expected NotEnoughSpace")
        } catch (e: DataPackTransaction.NotEnoughSpace) {
            assertEquals(t.neededBytes(both), e.needed)
        }
        assertEquals("core q3g" to "layer q3g", installed(dir))
        assertEquals(setOf(core.fileName, layer.fileName), dir.list()!!.toSet())
    }

    @Test
    fun filesTheNativeSearchCannotOpenAreRolledBack() {
        val dir = folder()
        assertThrows { transaction(dir, validate = { false }).install(both, Server(served)) }
        assertEquals("core q3g" to "layer q3g", installed(dir))
        onlyPacksLeft(dir)
        try {
            transaction(dir, validate = { error("native crash") }).install(both, Server(served))
            fail("expected the native failure")
        } catch (_: IllegalStateException) {
        }
        assertEquals("core q3g" to "layer q3g", installed(dir))
    }

    @Test
    fun aRenameFailingHalfwayRestoresEverything() {
        val dir = folder()
        var renames = 0
        // Journal, core to .prev, staged core in, then the layer's move fails.
        val failing = { a: File, b: File -> if (b.name.endsWith(".prev") && ++renames == 2) false else a.renameTo(b) }
        assertThrows { transaction(dir, rename = failing).install(both, Server(served)) }
        assertEquals("core q3g" to "layer q3g", installed(dir))
        onlyPacksLeft(dir)
    }

    @Test
    fun anAppKilledAtAnyPointOfTheSwitchComesBackToOneConsistentVersion() {
        // The switch makes at most 1 + 2 * 2 + 1 renames: kill the app before each of them in turn.
        for (killAt in 1..6) {
            val dir = folder()
            var n = 0
            val killing = { a: File, b: File ->
                if (++n == killAt && b.name != core.fileName + ".staged" && b.name != layer.fileName + ".staged") {
                    throw Killed()
                }
                a.renameTo(b)
            }
            try {
                transaction(dir, rename = killing).install(both, Server(served))
            } catch (_: Killed) {
            }
            // Next start: the app recovers before the native search opens the folder.
            transaction(dir).recover()
            val state = installed(dir)
            assertTrue(
                "kill at $killAt: $state",
                state == ("core q3g" to "layer q3g") || state == ("core 2026-12-22" to "layer 2026-12-22"),
            )
            // Killed before the switch: what was received serves the next try.
            onlyPacksLeft(dir, except = ".staged")
        }
    }

    @Test
    fun aFirstInstallKilledBeforeValidationLeavesNoHalfPair() {
        val dir = folder(withPrevious = false)
        var validating = false
        try {
            transaction(dir, validate = {
                validating = true
                throw Killed()
            }).install(both, Server(served))
        } catch (_: Killed) {
        }
        assertTrue(validating)
        transaction(dir).recover()
        assertFalse(File(dir, core.fileName).exists() || File(dir, layer.fileName).exists())
    }

    @Test
    fun aValidatedSwitchKilledDuringCleanupKeepsTheNewVersion() {
        val dir = folder()
        val t = transaction(dir, validate = { throw Killed() })
        try {
            t.install(both, Server(served))
        } catch (_: Killed) {
        }
        // Killed while validating: rolled back at next start.
        transaction(dir).recover()
        assertEquals("core q3g" to "layer q3g", installed(dir))
        // A validated journal left behind (killed while removing .prev) only finishes the cleanup.
        transaction(dir).install(both, Server(served))
        File(dir, core.fileName + ".prev").writeText("core q3g")
        File(dir, DataPackTransaction.JOURNAL).writeText("validated\n${core.fileName}\t0\n${layer.fileName}\t0\n")
        transaction(dir).recover()
        assertEquals("core 2026-12-22" to "layer 2026-12-22", installed(dir))
        onlyPacksLeft(dir)
    }

    /** The process dies: nothing in the transaction may catch it, so it is not an Exception. */
    private class Killed : Error("killed")

    private fun assertThrows(block: () -> Any?) {
        try {
            block()
            fail("expected a failure")
        } catch (_: IOException) {
        }
    }
}
