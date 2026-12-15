package fr.hexoria.volt.ev

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.StringReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IrvePackUpdateTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val header = "id_station_itinerance,id_pdc_itinerance,nom_station,condition_acces,puissance_nominale," +
        "prise_type_combo_ccs,prise_type_2,prise_type_chademo,consolidated_latitude,consolidated_longitude," +
        "datagouv_last_modified,nom_enseigne,nom_operateur,tarification,paiement_cb"

    private fun csv(stations: Int, modified: String = "2026-12-10T08:00:00"): String = buildString {
        append(header).append('\n')
        repeat(stations) {
            append("FR$it,FR${it}P1,Station $it,Accès libre,50,true,false,false,45.$it,5.$it,$modified,Net,Op,,\n")
        }
    }

    private val today = "2026-12-15"
    private val none = IrvePackUpdater.Current(null, 0)

    private fun target() = File(tmp.root, "volt/irve_stations.pack")

    private fun download(text: String, total: Long? = text.toByteArray().size.toLong()) =
        IrvePackUpdater.Download(text.byteInputStream(), total)

    private fun IrvePackUpdater.convert(
        text: String,
        run: IrvePackUpdater.Run = IrvePackUpdater.Run(),
        current: IrvePackUpdater.Current = none,
        total: Long? = text.toByteArray().size.toLong(),
    ): IrvePack.Result = update(run, { download(text, total) }, today, current) { it }

    private fun update(
        text: String,
        current: IrvePackUpdater.Current = none,
        total: Long? = text.toByteArray().size.toLong(),
    ) = IrvePackUpdater(target()).convert(text, current = current, total = total)

    private fun leftovers() = tmp.root.walk().filter { it.name.endsWith(".tmp") || it.name.endsWith(".bak") }.toList()

    @Test
    fun installsACheckedPackAndLeavesNoTemporaryFile() {
        val phases = mutableListOf<IrvePackUpdater.Phase>()
        val run = IrvePackUpdater.Run { phase, _, _ -> phases += phase }
        val pack = IrvePackUpdater(target()).update(run, { download(csv(10), null) }, today, none) { it }
        assertEquals(10, pack.stations.size)
        assertEquals(10, target().inputStream().use { IrvePack.readGzip(it) }.stations.size)
        assertEquals(listOf(IrvePackUpdater.Phase.CHECKING, IrvePackUpdater.Phase.INSTALLING), phases)
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun refusedUpdatesKeepTheInstalledPack() {
        update(csv(10))
        val before = target().readBytes()
        val current = IrvePackUpdater.Current("2026-12-10", 10)
        val cases = mapOf(
            "cut inside quotes" to csv(10) + "FR99,P,\"Station coupée",
            "short last row" to csv(10) + "FR99,FR99P1,Station",
            "content-length mismatch" to csv(5),
            "no source date" to csv(10, modified = ""),
            "invalid source date" to csv(10, modified = "2026-13-45"),
            "future source date" to csv(10, modified = "2027-01-01"),
            "older than installed" to csv(10, modified = "2026-11-01"),
            "far fewer stations" to csv(7),
            "no station" to header,
        )
        for ((name, text) in cases) {
            val total = if (name == "content-length mismatch") text.length + 100L else text.toByteArray().size.toLong()
            assertThrows(name, java.io.IOException::class.java) { update(text, current, total) }
            assertArrayEquals(name, before, target().readBytes())
        }
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun cancelStopsAndKeepsThePack() {
        update(csv(10))
        val before = target().readBytes()
        val updater = IrvePackUpdater(target())
        val run = IrvePackUpdater.Run()
        val input = object : InputStream() {
            val data = ByteArrayInputStream(csv(10).toByteArray())

            override fun read(): Int {
                run.cancel()
                return data.read()
            }
        }
        assertThrows(IrvePackUpdater.CancelledException::class.java) {
            updater.update(run, { IrvePackUpdater.Download(input, null) }, today, none) { it }
        }
        assertArrayEquals(before, target().readBytes())
        assertFalse(updater.isRunning)
        // A new run is not affected by the old cancel.
        assertEquals(10, updater.convert(csv(10)).stations.size)
    }

    @Test
    fun cancelBeforeTheWorkerStartsIsNotLost() {
        val run = IrvePackUpdater.Run()
        run.cancel()
        var opened = false
        assertThrows(IrvePackUpdater.CancelledException::class.java) {
            IrvePackUpdater(target()).update(run, {
                opened = true
                download(csv(3))
            }, today, none) { it }
        }
        assertFalse("must not even connect", opened)
        assertFalse(target().exists())
    }

    @Test
    fun cancelWhileConnectingAbortsTheConnection() {
        update(csv(10))
        val before = target().readBytes()
        val run = IrvePackUpdater.Run()
        var aborted = 0
        val open = {
            run.whenCancelled { aborted++ }
            // The user presses Cancel while the server has not answered yet.
            run.cancel()
            download(csv(10))
        }
        assertThrows(IrvePackUpdater.CancelledException::class.java) {
            IrvePackUpdater(target()).update(run, open, today, none) { it }
        }
        assertEquals(1, aborted)
        assertArrayEquals(before, target().readBytes())
        // Registered after the cancel: runs at once.
        run.whenCancelled { aborted++ }
        assertEquals(2, aborted)
    }

    @Test
    fun onlyOneUpdateAtATime() {
        val updater = IrvePackUpdater(target())
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = object : InputStream() {
            val data = ByteArrayInputStream(csv(3).toByteArray())

            override fun read(): Int {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                return data.read()
            }
        }
        var first: Result<IrvePack.Result>? = null
        val slowRun = IrvePackUpdater.Run()
        val thread = Thread {
            first = runCatching {
                updater.update(slowRun, { IrvePackUpdater.Download(slow, null) }, today, none) { it }
            }
        }
        thread.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(updater.isRunning)
        assertThrows(IrvePackUpdater.AlreadyRunningException::class.java) { updater.convert(csv(3)) }
        release.countDown()
        thread.join(10_000)
        assertEquals(3, first!!.getOrThrow().stations.size)
        assertFalse(updater.isRunning)
    }

    @Test
    fun failedRenameKeepsThePreviousPack() {
        update(csv(10))
        val before = target().readBytes()
        val failing = IrvePackUpdater(target()) { _, _ -> false }
        assertThrows(java.io.IOException::class.java) {
            failing.convert(csv(12), current = IrvePackUpdater.Current("2026-12-10", 10))
        }
        assertArrayEquals(before, target().readBytes())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun failingIndexBuildInstallsNothing() {
        update(csv(10))
        val before = target().readBytes()
        assertThrows(OutOfMemoryError::class.java) {
            IrvePackUpdater(target()).update(IrvePackUpdater.Run(), { download(csv(12)) }, today, none) {
                throw OutOfMemoryError("simulated while building the station index")
            }
        }
        assertArrayEquals(before, target().readBytes())
        assertTrue(leftovers().isEmpty())
    }

    @Test
    fun oldPackStaysInPlaceUntilTheSingleRename() {
        update(csv(10))
        val before = target().readBytes()
        // Whenever the process could be killed before the rename, the installed pack is the old one, whole.
        IrvePackUpdater(target()).update(IrvePackUpdater.Run(), { download(csv(12)) }, today, none) {
            assertArrayEquals(before, target().readBytes())
            assertFalse(File(target().path + ".bak").exists())
        }
        assertEquals(12, target().inputStream().use { IrvePack.readGzip(it) }.stations.size)
    }

    @Test
    fun leftoversOfAKilledUpdateAreRemoved() {
        update(csv(10))
        val before = target().readBytes()
        File(target().path + ".tmp").writeText("half written")
        File(target().path + ".bak").writeBytes(before)
        IrvePackUpdater(target()).cleanLeftovers()
        assertTrue(leftovers().isEmpty())
        assertArrayEquals(before, target().readBytes())
    }

    private fun gzip(text: String): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun packText(date: String, stations: Int, broken: Int = 0) = buildString {
        append("# Volt IRVE pack v1\n# Source last modified: $date; generated: $date\n")
        repeat(stations) { append("S$it\t45.0\t5.0\t50\tC\t1\tNet\tName\t\t\n") }
        repeat(broken) { append("garbage line\n") }
    }

    private fun candidate(name: String, bytes: ByteArray) = PackCandidate(name) { bytes.inputStream() }

    @Test
    fun startupPicksTheNewestUsablePack() {
        val bundled = candidate("bundled", gzip(packText("2026-12-15", 5)))
        val newer = candidate("downloaded", gzip(packText("2026-12-20", 6)))
        val older = candidate("downloaded", gzip(packText("2026-12-01", 6)))
        val damagedBody = candidate("downloaded", gzip(packText("2026-12-20", 6, broken = 3)))
        val cut = gzip(packText("2026-12-20", 2000)).let { candidate("downloaded", it.copyOf(it.size / 2)) }
        val undated = candidate("downloaded", gzip(packText("someday", 6)))
        val notGzip = candidate("downloaded", "hello".toByteArray())

        assertEquals("downloaded", IrvePackChecks.loadNewest(listOf(newer, bundled))!!.name)
        for (bad in listOf(older, damagedBody, cut, undated, notGzip)) {
            val errors = mutableListOf<String>()
            val loaded = IrvePackChecks.loadNewest(listOf(bad, bundled)) { name, _ -> errors += name }
            assertEquals("bundled", loaded!!.name)
            assertEquals(5, loaded.pack.stations.size)
        }
        assertNull(IrvePackChecks.loadNewest(listOf(notGzip)))
    }

    @Test
    fun dateValidation() {
        assertTrue(IrvePackChecks.isValidDate("2026-12-15"))
        assertTrue(IrvePackChecks.isValidDate("2028-02-29"))
        for (bad in listOf(null, "", "2026-02-30", "2026-13-01", "2026-12-15T10", "15/12/2026", "2026-1-5")) {
            assertFalse("$bad", IrvePackChecks.isValidDate(bad))
        }
    }

    /** Same CSV through tools/volt/irve_pack.py and IrveCsv: the station lines must be identical. */
    @Test
    fun kotlinConverterMatchesPythonScript() {
        val script = File("../../../tools/volt/irve_pack.py")
        val sample = File("src/test/resources/irve_sample.csv")
        assumeTrue("script or sample not found from ${File(".").absolutePath}", script.exists() && sample.exists())
        val python = File(tmp.root, "py.pack")
        val process = runCatching {
            ProcessBuilder("python3", "-I", script.path, sample.path, python.path).redirectErrorStream(true).start()
        }.getOrNull()
        assumeTrue("python3 not available", process != null)
        val output = process!!.inputStream.bufferedReader().readText()
        assertEquals(output, 0, process.waitFor())

        val kotlin = ByteArrayOutputStream()
        sample.bufferedReader().use { IrveCsv.toPack(it, kotlin, "2026-12-15") }
        fun lines(bytes: ByteArray) = java.util.zip.GZIPInputStream(bytes.inputStream()).bufferedReader().readLines()
            .filterNot { it.startsWith("# Source last modified") }
        val expected = lines(python.readBytes())
        val actual = lines(kotlin.toByteArray())
        assertTrue("sample too small: ${expected.size}", expected.size > 100)
        assertEquals(expected, actual)
        // The date line differs only by the generation day.
        val pyHeader = IrvePack.readHeaderGzip(python.inputStream())
        assertEquals(
            IrvePack.sourceDate(pyHeader),
            IrvePack.sourceDate(IrvePack.readHeaderGzip(kotlin.toByteArray().inputStream())),
        )
    }

    @Test
    fun converterRejectsCutFiles() {
        val out = ByteArrayOutputStream()
        assertThrows(java.io.IOException::class.java) {
            IrveCsv.toPack(StringReader(csv(3) + "FR9,P,\"open quote"), out, today)
        }
    }
}
