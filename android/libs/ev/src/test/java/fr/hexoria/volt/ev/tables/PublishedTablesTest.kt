package fr.hexoria.volt.ev.tables

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A release about to be published (tools/volt/packs/tables_release.py), read by the code of the app as a phone will.
 * Skipped unless VOLT_TABLES_RELEASE gives its folder (.github/workflows/volt-data.yaml).
 */
class PublishedTablesTest {
    @Test
    fun theAppReadsEveryTableOfTheRelease() {
        val dir = System.getenv("VOLT_TABLES_RELEASE")?.let(::File)
        assumeTrue("VOLT_TABLES_RELEASE not set", dir != null)
        val manifest = TableManifest.parse(File(dir, "manifest.json").readText(), appVersion = Long.MAX_VALUE)
        assertTrue("for a newer app: ${manifest.needNewerApp}", manifest.needNewerApp.isEmpty())
        for (e in manifest.entries) {
            val file = File(dir, e.url.substringAfter("/packs/${TableManifest.COUNTRY}/")).readBytes()
            assertEquals(e.url, e.sha256, TableStore.sha256(file))
            val content = if (e.gzip) java.util.zip.GZIPInputStream(file.inputStream()).readBytes() else file
            assertEquals(e.url, e.installedSha256, TableStore.sha256(content))
            val rows = e.table.rows(content.inputStream())
            assertTrue("${e.table.id}: $rows rows", rows > if (e.table == DataTable.SETTINGS) 0 else MIN_ROWS)
            assertEquals(e.table.dateOf(content.inputStream()), e.version.take(DATE))
        }
    }

    private companion object {
        /** Every table has hundreds of rows today. */
        const val MIN_ROWS = 100
        const val DATE = 10
    }
}
