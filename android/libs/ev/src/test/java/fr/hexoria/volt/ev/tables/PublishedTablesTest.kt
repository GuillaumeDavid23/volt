package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.packs.Ed25519
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.net.URI
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A release about to be published (tools/volt/packs/tables_release.py), read by the code of the app as a phone will.
 * Skipped unless VOLT_TABLES_RELEASE gives its folder (.github/workflows/volt-data.yaml), or VOLT_TABLES_URL the
 * manifest of the server for the check that follows a publication (docs/volt/REMOTE_UPDATES.md).
 */
class PublishedTablesTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theAppReadsEveryTableOfTheRelease() {
        val dir = System.getenv("VOLT_TABLES_RELEASE")?.let(::File)
        assumeTrue("VOLT_TABLES_RELEASE not set", dir != null)
        val manifest = TableManifest.parse(File(dir, "manifest.json").readText(), appVersion = Long.MAX_VALUE)
        assertTrue("for a newer app: ${manifest.needNewerApp}", manifest.needNewerApp.isEmpty())
        for (e in manifest.entries) {
            val file = File(dir, e.url.substringAfter("/packs/${TableManifest.COUNTRY}/")).readBytes()
            assertEquals(e.url, e.sha256, TableStore.sha256(file))
            val content = if (e.gzip) GZIPInputStream(file.inputStream()).readBytes() else file
            assertEquals(e.url, e.installedSha256, TableStore.sha256(content))
            val rows = e.table.rows(content.inputStream())
            assertTrue("${e.table.id}: $rows rows", rows > if (e.table == DataTable.SETTINGS) 0 else MIN_ROWS)
            assertEquals(e.table.dateOf(content.inputStream()), e.version.take(DATE))
        }
    }

    @Test
    fun aPhoneTakesWhatTheServerPublishes() {
        val url = System.getenv("VOLT_TABLES_URL")
        assumeTrue("VOLT_TABLES_URL not set", url != null)
        val keys = File(ASSETS, "data-keys").listFiles { f -> f.extension == "pem" }!!
            .map { Ed25519.publicKeyFromPem(it.readText()) }
        var asked = 0
        fun check(): TableUpdate.Outcome {
            val store = TableStore(folder.root)
            store.start(crashed = false, tripUnderWay = false)
            val app = TableUpdate.App(Long.MAX_VALUE, keys)
            return TableUpdate(store, app, RolloutBucket("test"), ::bundled) { u, max ->
                asked++
                try {
                    URI(u).toURL().openStream().use { TableUpdate.read(it, max) }
                } catch (_: FileNotFoundException) {
                    null
                }
            }.run(url!!) { true }
        }
        val first = check()
        println("first check: $first, $asked requests")
        val before = asked
        assertEquals(TableUpdate.Outcome.UP_TO_DATE, check())
        assertEquals("nothing is downloaded twice", before + 2, asked)
        val store = TableStore(folder.root)
        for (t in DataTable.entries) println("${t.id}: ${store.version(t, bundled(t)?.use(t::dateOf))}")
    }

    /** The files of this checkout, as the APK ships them. */
    private fun bundled(table: DataTable): InputStream? {
        val name = table.asset ?: return null
        val file = File(ASSETS, name)
        return if (file.exists()) file.inputStream() else GZIPInputStream(File(ASSETS, "$name.gz").inputStream())
    }

    private companion object {
        const val ASSETS = "../../app/src/main/assets/volt"

        /** Every table has hundreds of rows today. */
        const val MIN_ROWS = 100
        const val DATE = 10
    }
}
