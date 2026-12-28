package fr.hexoria.volt.ev.tables

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.zip.GZIPOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The whole way of a table, from a signed manifest to the file the app opens, with a server made of a map. */
class TableUpdateTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val publicKey = keys.public.encoded.takeLast(32).toByteArray()
    private val server = mutableMapOf<String, ByteArray>()
    private val asked = mutableListOf<String>()
    private var now = 1_000_000_000_000L
    private lateinit var dir: File
    private lateinit var store: TableStore

    @Before
    fun setUp() {
        dir = File(tmp.root, "tables")
        store = open()
    }

    private fun open() = TableStore(dir) { now }

    private fun restart(crashed: Boolean = false, trip: Boolean = false): Boolean {
        store = open()
        return store.start(crashed, trip)
    }

    private fun food(rows: Int, date: String) = (
        "# Généré le $date\n" +
            (1..rows).joinToString("\n") { "FRTESTP%04d\t1200\tr\tx\t".format(it) }
        ).toByteArray()

    private fun settings(date: String, penalty: Int = 900) =
        """{"generated": "$date", "schema": 1, "numbers": {"planner.extra_stop_penalty_s": $penalty}}""".toByteArray()

    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }
        .toByteArray()

    private fun entry(
        id: String,
        version: String,
        content: ByteArray,
        gzip: Boolean = true,
        extra: String = "",
    ): String {
        val file = if (gzip) gz(content) else content
        val url = "https://volt.hexoria.fr/packs/XV/tables/$id-$version"
        server[url] = file
        return """{"id": "tables/$id", "kind": "tables", "format_schema": 1, "version": "$version", "url": "$url",
            "compression": "${if (gzip) "gzip" else "none"}", "size": ${file.size},
            "sha256": "${TableStore.sha256(file)}", "installed_size": ${content.size},
            "installed_sha256": "${TableStore.sha256(content)}"$extra}"""
    }

    private fun publish(vararg entries: String, issued: String = "2026-12-28T06:00:00Z", rollout: Int = 100) {
        val m = """{"schema": 2, "country": "XV", "issued_at": "$issued", "rollout": $rollout,
            "files": [${entries.joinToString()}]}""".toByteArray()
        server[MANIFEST] = m
        server["$MANIFEST.sig"] = Signature.getInstance("Ed25519").run {
            initSign(keys.private)
            update(m)
            sign()
        }
    }

    private fun check(app: Long = 100, wifi: Boolean = true, phone: String = "a", shipped: ByteArray? = null) =
        TableUpdate(
            store,
            TableUpdate.App(app, listOf(publicKey)),
            RolloutBucket(phone),
            bundled = { t -> shipped?.takeIf { t == DataTable.CHARGER_FOOD }?.inputStream() },
        ) { url, _ ->
            asked += url
            server[url]
        }.run(MANIFEST) { wifi }

    private fun version(t: DataTable) = store.version(t, null)

    private fun penalty() = store.open(DataTable.SETTINGS, null)
        ?.let { RemoteSettings.parse(it.reader().readText()).number(RemoteNumber.EXTRA_STOP_PENALTY_S) }

    private fun release(date: String, penalty: Int, hour: Int) =
        publish(entry("settings", date, settings(date, penalty)), issued = "2026-12-28T%02d:00:00Z".format(hour))

    @Test
    fun aReleaseIsUsedFromTheNextStartOnly() {
        publish(entry("settings", "2026-12-28", settings("2026-12-28")))
        assertEquals(TableUpdate.Outcome.STAGED, check())
        assertNull(penalty())
        restart()
        assertEquals(900.0, penalty()!!, 0.0)
        assertEquals("2026-12-28", version(DataTable.SETTINGS))
        asked.clear()
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())
        assertEquals(listOf(MANIFEST, "$MANIFEST.sig"), asked)
    }

    @Test
    fun nothingChangesUnderATrip() {
        release("2026-12-28", 900, 6)
        check()
        restart(trip = true)
        assertNull(penalty())
        restart(trip = false)
        assertEquals(900.0, penalty()!!, 0.0)
    }

    @Test
    fun nothingPublishedIsNotAFailure() = assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())

    @Test
    fun aDocumentSignedByAnotherKeyOrChangedIsRefused() {
        publish(entry("settings", "2026-12-28", settings("2026-12-28")))
        server[MANIFEST] = String(server.getValue(MANIFEST)).replace("T06", "T07").toByteArray()
        assertThrows(IOException::class.java) { check() }
        server.remove("$MANIFEST.sig")
        assertThrows(IOException::class.java) { check() }
        assertNull(store.staged)
    }

    @Test
    fun aDamagedOrWrongFileLeavesWhatIsInUse() {
        val shipped = food(100, "2026-12-01")
        publish(entry("charger-food", "2026-12-28", food(100, "2026-12-28")))
        server.replaceAll { url, file -> if ("tables" in url) gz(food(100, "2026-12-27")) else file }
        assertThrows(IOException::class.java) { check(shipped = shipped) }
        // Well signed, but three quarters of the rows are gone.
        publish(entry("charger-food", "2026-12-28", food(25, "2026-12-28")))
        assertThrows(IOException::class.java) { check(shipped = shipped) }
        // One bad table refuses the good one published with it: they go together.
        val good = entry("settings", "2026-12-28", settings("2026-12-28"))
        publish(good, entry("charger-food", "2026-12-28", "no table".toByteArray()))
        assertThrows(IOException::class.java) { check(shipped = shipped) }
        publish(entry("settings", "2026-12-28", settings("2026-12-28", penalty = 1)))
        assertThrows(IllegalArgumentException::class.java) { check() }
        assertNull(store.staged)
        publish(entry("charger-food", "2026-12-28", food(90, "2026-12-28")))
        assertEquals(TableUpdate.Outcome.STAGED, check(shipped = shipped))
    }

    @Test
    fun theApkWinsOnceItsTableIsAsRecentUnlessItIsReplaced() {
        val shipped = food(10, "2026-12-28")
        publish(entry("charger-food", "2026-12-28", food(11, "2026-12-28")))
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check(shipped = shipped))
        val replaces = ", \"replaces\": \"2026-12-28\""
        publish(
            entry("charger-food", "2026-12-20", food(12, "2026-12-20"), extra = replaces),
            issued = "2026-12-28T07:00:00Z",
        )
        assertEquals(TableUpdate.Outcome.STAGED, check(shipped = shipped))
        restart()
        assertEquals("2026-12-20", store.version(DataTable.CHARGER_FOOD, "2026-12-28"))
        // The next APK has the correction.
        assertEquals("2027-01-05", store.version(DataTable.CHARGER_FOOD, "2027-01-05"))
        assertNull(store.open(DataTable.CHARGER_FOOD, "2027-01-05"))
    }

    @Test
    fun anOlderManifestIsIgnoredAndAnEmptyOneGivesTheApkBack() {
        release("2026-12-28", 900, 6)
        val first = server.toMap()
        check()
        restart()
        release("2026-12-29", 1000, 7)
        check()
        restart()
        assertEquals(1000.0, penalty()!!, 0.0)
        server.putAll(first)
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())
        restart()
        assertEquals(1000.0, penalty()!!, 0.0)
        publish(issued = "2026-12-28T08:00:00Z")
        check()
        restart()
        assertNull(penalty())
    }

    @Test
    fun aReleaseWithdrawnBeforeTheRestartNeverComesIntoUse() {
        release("2026-12-28", 900, 6)
        check()
        restart()
        release("2026-12-29", 1000, 7)
        check()
        release("2026-12-28", 900, 8)
        assertEquals(TableUpdate.Outcome.STAGED, check())
        assertNull(store.staged)
        restart()
        assertEquals(900.0, penalty()!!, 0.0)
    }

    @Test
    fun twoCrashesAfterAChangeTakeItBackForGood() {
        release("2026-12-28", 900, 6)
        check()
        restart()
        now += 10 * DAY_MS
        release("2026-12-29", 1000, 7)
        check()
        assertFalse(restart())
        assertFalse(restart(crashed = true))
        assertEquals(1000.0, penalty()!!, 0.0)
        // Even with the trip it crashed on: the app has to start.
        assertTrue(restart(crashed = true, trip = true))
        assertEquals(900.0, penalty()!!, 0.0)
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())
        assertNull(store.staged)
        // The correction comes.
        release("2026-12-30", 1100, 8)
        assertEquals(TableUpdate.Outcome.STAGED, check())
        restart()
        assertEquals(1100.0, penalty()!!, 0.0)
    }

    @Test
    fun crashesLongAfterAChangeAreNotItsFault() {
        release("2026-12-28", 900, 6)
        check()
        restart()
        now += 4 * DAY_MS
        repeat(5) { assertFalse(restart(crashed = true)) }
        assertEquals(900.0, penalty()!!, 0.0)
    }

    @Test
    fun aDamagedFileFallsBackToTheApkAndComesBack() {
        release("2026-12-28", 900, 6)
        check()
        restart()
        dir.listFiles { f -> f.name.endsWith(".table") }!!.single().writeText("damaged")
        assertNull(penalty())
        assertEquals(TableUpdate.Outcome.STAGED, check())
        assertEquals(900.0, penalty()!!, 0.0)
        File(dir, "state.json").writeText("{\"active\": ")
        restart()
        assertNull(penalty())
        assertEquals(TableUpdate.Outcome.STAGED, check())
    }

    @Test
    fun aTableKeptInALayoutThisAppNoLongerReadsIsForgotten() {
        release("2026-12-28", 900, 6)
        check()
        restart()
        val state = File(dir, "state.json")
        state.writeText(state.readText().replace("\"format\":1", "\"format\":0"))
        restart()
        assertNull(penalty())
    }

    @Test
    fun aPhoneOutsideTheShareTakesTheSameReleaseLater() {
        val e = entry("settings", "2026-12-28", settings("2026-12-28"))
        publish(e, rollout = 0)
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())
        publish(e, rollout = 100)
        assertEquals(TableUpdate.Outcome.STAGED, check())
    }

    @Test
    fun aShareIsStableAndCloseToWhatIsAsked() {
        val taken = (1..2000).count { RolloutBucket("phone$it").of("x") < 20 }
        assertTrue("$taken", taken in 320..480)
        val phone = RolloutBucket("one")
        assertEquals(phone.of("a"), phone.of("a"))
        assertNotEquals((1..20).map { phone.of("a$it") }, (1..20).map { phone.of("b$it") })
    }

    @Test
    fun bigFilesWaitForTheWifiAndNewerFormatsForTheApp() {
        publish(entry("settings", "2026-12-28", settings("2026-12-28"), gzip = false, extra = ", \"min_app\": 200"))
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check(app = 199))
        assertEquals(TableUpdate.Outcome.WAITING_FOR_WIFI, check(app = 200, wifi = false))
        assertEquals(TableUpdate.Outcome.STAGED, check(app = 200))
    }

    @Test
    fun malformedManifestsAreRefused() {
        val e = entry("settings", "2026-12-28", settings("2026-12-28"))
        val good = """{"schema": 2, "country": "XV", "issued_at": "2026-12-28T06:00:00Z", "files": [$e]}"""
        assertEquals(1, TableManifest.parse(good, 1).entries.size)
        assertTrue(TableManifest.parse(good.replace("tables/settings", "tables/later"), 1).entries.isEmpty())
        val newer = TableManifest.parse(good.replace("\"format_schema\": 1", "\"format_schema\": 2"), 1)
        assertEquals(listOf(DataTable.SETTINGS), newer.needNewerApp)
        val bad = listOf(
            good.replace("\"XV\"", "\"FR\""),
            good.replace("2026-12-28T06:00:00Z", "2026-12-28"),
            good.replace("https://", "http://"),
            good.replace("\"version\": \"2026-12-28\"", "\"version\": \"28/12\""),
            good.replace("gzip", "zstd"),
            good.replace("[$e]", "[$e, $e]"),
            good.replace("\"files\"", "\"rollout\": 101, \"files\""),
        )
        for (json in bad) assertThrows(json, IllegalArgumentException::class.java) { TableManifest.parse(json, 1) }
    }

    @Test
    fun everyTableOfTheApkIsReadAndDated() {
        for (table in DataTable.entries) {
            val name = table.asset ?: continue
            val assets = File("../../app/src/main/assets/volt")
            val bytes = File(assets, name).takeIf { it.isFile }?.readBytes()
                ?: java.util.zip.GZIPInputStream(File(assets, "$name.gz").inputStream()).readBytes()
            assertTrue(name, table.rows(bytes.inputStream()) > 10)
            assertTrue(name, Regex("^20\\d\\d-\\d\\d-\\d\\d$").matches(table.dateOf(bytes.inputStream()).orEmpty()))
        }
    }

    private companion object {
        const val MANIFEST = "https://volt.hexoria.fr/packs/XV/manifest.json"
        const val DAY_MS = 24 * 3_600_000L
    }
}
