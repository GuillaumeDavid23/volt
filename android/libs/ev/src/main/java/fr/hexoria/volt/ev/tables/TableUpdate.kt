package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.packs.Ed25519
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** One check of the national tables, without Android: read, decide, download, check, stage. Blocking. */
class TableUpdate(
    private val store: TableStore,
    private val app: App,
    private val bucket: RolloutBucket,
    /** The APK's own file; null when it ships none. */
    private val bundled: (DataTable) -> InputStream?,
    private val fetch: Fetch,
) {
    /** [keys]: the public data keys it ships with. [allowTestHost]: a development build. */
    class App(val version: Long, val keys: List<ByteArray>, val allowTestHost: Boolean = false)

    /** The bytes of an address, at most [max]; null when the server has no such file. Throws [IOException]. */
    fun interface Fetch {
        fun get(url: String, max: Long): ByteArray?
    }

    enum class Outcome { UP_TO_DATE, STAGED, WAITING_FOR_WIFI }

    private val bundledVersion = DataTable.entries.associateWith { t -> bundled(t)?.use(t::dateOf) }

    /** [mayDownload] is asked with the size of the files to come. Throws what [Fetch] does, or for a bad release. */
    fun run(manifestUrl: String, mayDownload: (Long) -> Boolean): Outcome {
        val bytes = fetch.get(manifestUrl, MAX_MANIFEST) ?: return Outcome.UP_TO_DATE // nothing published yet
        val signature = fetch.get("$manifestUrl.sig", MAX_MANIFEST) ?: throw IOException("no signature")
        if (app.keys.none { Ed25519.verify(it, bytes, signature) }) throw IOException("bad signature")
        val manifest = TableManifest.parse(String(bytes, Charsets.UTF_8), app.version, app.allowTestHost)
        val plan = store.plan(manifest, bundledVersion::get)
        if (plan !is TableStore.Plan.Take) {
            if (plan is TableStore.Plan.UpToDate) store.seen(manifest.issuedAt)
            return Outcome.UP_TO_DATE
        }
        // Not marked as seen: the same release may reach this phone when its share grows.
        if (bucket.of(plan.release.fingerprint) >= manifest.rollout) return Outcome.UP_TO_DATE
        if (plan.download.isNotEmpty() && !mayDownload(plan.download.sumOf { it.size })) return Outcome.WAITING_FOR_WIFI
        val files = plan.download.associate { it.installedSha256 to checked(it) }
        files.forEach { (sha, content) -> store.keep(sha, content) }
        store.stage(plan.release)
        return Outcome.STAGED
    }

    private fun checked(e: TableEntry): ByteArray {
        val id = e.table.id
        val file = fetch.get(e.url, e.size) ?: throw IOException("$id is missing on the server")
        ensure(TableStore.sha256(file) == e.sha256) { "$id does not match the manifest" }
        val content = if (e.gzip) gunzip(file, e.installedSize) else file
        ensure(TableStore.sha256(content) == e.installedSha256) { "$id does not match the manifest once opened" }
        // Read as the app will read it: a well signed file can still be the wrong one.
        val rows = e.table.rows(content.inputStream())
        val now = (store.open(e.table, bundledVersion[e.table]) ?: bundled(e.table))?.use(e.table::rows) ?: 0
        ensure(rows > 0 && rows >= now * MIN_KEPT_SHARE) { "$id has $rows rows, $now in use" }
        return content
    }

    private fun gunzip(file: ByteArray, size: Long): ByteArray =
        GZIPInputStream(file.inputStream()).use { read(it, size) }

    private inline fun ensure(condition: Boolean, message: () -> String) {
        if (!condition) throw IOException(message())
    }

    companion object {
        private const val MAX_MANIFEST = 256L * 1024
        private const val BUFFER = 16 * 1024

        /** Same rule as the charger update of the settings (IrvePackUpdater). */
        private const val MIN_KEPT_SHARE = 0.8

        /** Everything in [input], refused past [max] bytes. */
        fun read(input: InputStream, max: Long): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return out.toByteArray()
                out.write(buffer, 0, n)
                if (out.size() > max) throw IOException("file larger than announced")
            }
        }
    }
}
