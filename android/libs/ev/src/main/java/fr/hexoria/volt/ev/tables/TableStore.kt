package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Tables that go together: what one manifest puts over the APK's. */
data class TableRelease(val issuedAt: String, val tables: Map<DataTable, Kept>) {
    /** [sha256] names the file on the phone too. */
    data class Kept(val version: String, val sha256: String, val replaces: String?) {
        fun over(bundled: String?) = bundled == null || version > bundled || (replaces != null && bundled <= replaces)
    }

    /** The same files under another date, or for more phones, are the same release. */
    val fingerprint: String get() = tables.toSortedMap().entries.joinToString("+") { it.key.id + ":" + it.value.sha256 }
}

/**
 * The tables on the phone. A release is staged whole, comes into use only when the app starts without a trip
 * under way, and the one before stays: back to it when the app crashes after the change. One small state file,
 * replaced by a rename, says which files count; whatever happens to it or to a file, the APK's tables remain.
 */
class TableStore(private val dir: File, private val nowMs: () -> Long = System::currentTimeMillis) {
    private data class State(
        /** Newest manifest accepted: an older one served again changes nothing. */
        val issuedAt: String = "",
        val active: TableRelease? = null,
        val previous: TableRelease? = null,
        val staged: TableRelease? = null,
        val trialUntilMs: Long = 0,
        val crashes: Int = 0,
        /** Fingerprints of the releases taken back on this phone. */
        val refused: List<String> = emptyList(),
    )

    private var state = read()

    val active: TableRelease? @Synchronized get() = state.active
    val staged: TableRelease? @Synchronized get() = state.staged

    /**
     * Once, when the app starts and before any table is read. [crashed]: the last run ended in a crash. [tripUnderWay]
     * keeps the tables that trip was planned with. True when a release was taken back.
     */
    @Synchronized
    fun start(crashed: Boolean, tripUnderWay: Boolean): Boolean {
        var s = state
        var takenBack = false
        if (crashed && nowMs() < s.trialUntilMs) {
            s = s.copy(crashes = s.crashes + 1)
            if (s.crashes >= MAX_CRASHES) {
                // Whatever trip is under way: the app has to start.
                val bad = s.active?.fingerprint
                s = s.copy(
                    active = s.previous,
                    previous = null,
                    staged = s.staged?.takeIf { it.fingerprint != bad },
                    trialUntilMs = 0,
                    crashes = 0,
                    refused = (s.refused + listOfNotNull(bad)).takeLast(MAX_REFUSED),
                )
                takenBack = true
            }
        }
        val staged = s.staged
        if (staged != null && !tripUnderWay && !takenBack) {
            s = s.copy(
                active = staged,
                previous = s.active,
                staged = null,
                trialUntilMs = nowMs() + TRIAL_MS,
                crashes = 0,
            )
        }
        if (s != state) save(s)
        return takenBack
    }

    /** The file of [table] in use, checked, or null for the APK's, whose version is [bundled]. */
    @Synchronized
    fun open(table: DataTable, bundled: String?): InputStream? {
        val kept = state.active?.tables?.get(table)?.takeIf { it.over(bundled) } ?: return null
        return bytes(kept)?.inputStream()
    }

    @Synchronized
    fun version(table: DataTable, bundled: String?): String? =
        state.active?.tables?.get(table)?.takeIf { it.over(bundled) && file(it.sha256).isFile }?.version ?: bundled

    /** What a manifest asks of this phone. */
    sealed interface Plan {
        /** Older than what is known, or a release that failed here. */
        data object Ignore : Plan

        data object UpToDate : Plan

        /** [download]: the files of [release] the phone does not have yet. */
        data class Take(val release: TableRelease, val download: List<TableEntry>) : Plan
    }

    /** [bundled] gives the version of the APK's table. */
    @Synchronized
    fun plan(manifest: TableManifest, bundled: (DataTable) -> String?): Plan {
        val entries = manifest.entries.filter { it.over(bundled(it.table)) }
        val release = TableRelease(
            manifest.issuedAt,
            entries.associate { it.table to TableRelease.Kept(it.version, it.installedSha256, it.replaces) },
        )
        val next = state.staged ?: state.active
        // Read, not only listed: a damaged file comes back this way.
        val missing = entries.filter { bytes(release.tables.getValue(it.table)) == null }
        return when {
            manifest.issuedAt < state.issuedAt || release.fingerprint in state.refused -> Plan.Ignore
            missing.isEmpty() && release.fingerprint == next?.fingerprint.orEmpty() -> Plan.UpToDate
            else -> Plan.Take(release, missing)
        }
    }

    /** One table of a release to come, already checked against its [sha256]. */
    @Synchronized
    fun keep(sha256: String, content: ByteArray) {
        dir.mkdirs()
        replace(file(sha256), content)
    }

    /** Every file of [release] was [keep]t or was here already: it waits for the next start. */
    @Synchronized
    fun stage(release: TableRelease) {
        // Back to what is in use before the staged one was: nothing to change at the next start.
        val same = release.fingerprint == state.active?.fingerprint.orEmpty()
        for ((table, kept) in release.tables) {
            if (bytes(kept) == null) throw IOException("${table.id} is not whole")
        }
        save(state.copy(issuedAt = release.issuedAt, staged = release.takeUnless { same }))
    }

    /** [issuedAt] changes nothing here, and nothing older counts any more. */
    @Synchronized
    fun seen(issuedAt: String) {
        if (issuedAt > state.issuedAt) save(state.copy(issuedAt = issuedAt))
    }

    private fun file(sha256: String) = File(dir, "$sha256.table")

    private fun bytes(kept: TableRelease.Kept): ByteArray? = try {
        file(kept.sha256).readBytes().takeIf { sha256(it) == kept.sha256 }
    } catch (@Suppress("SwallowedException") e: IOException) {
        null
    }

    private fun save(s: State) {
        dir.mkdirs()
        replace(File(dir, STATE), write(s).toByteArray())
        state = s
        val used = listOfNotNull(s.active, s.previous, s.staged).flatMap { r -> r.tables.values.map { it.sha256 } }
        dir.listFiles { f -> f.name.endsWith(".table") && f.name.removeSuffix(".table") !in used }.orEmpty()
            .forEach { it.delete() }
    }

    private fun replace(target: File, content: ByteArray) {
        val tmp = File(dir, target.name + ".tmp")
        tmp.outputStream().use {
            it.write(content)
            it.fd.sync()
        }
        if (!tmp.renameTo(target)) throw IOException("cannot write ${target.name}")
    }

    private fun write(s: State): String {
        fun q(v: String) = MiniJson.quote(v)
        fun release(r: TableRelease?): String = if (r == null) {
            "null"
        } else {
            val tables = r.tables.entries.joinToString(",") { (t, k) ->
                val replaces = k.replaces?.let { ""","replaces":${q(it)}""" }.orEmpty()
                """${q(t.id)}:{"format":${t.format},"version":${q(k.version)},"sha256":${q(k.sha256)}$replaces}"""
            }
            """{"issued_at":${q(r.issuedAt)},"tables":{$tables}}"""
        }
        return """{"issued_at":${q(s.issuedAt)},"active":${release(s.active)},"previous":${release(s.previous)},""" +
            """"staged":${release(s.staged)},"trial_until":${s.trialUntilMs},"crashes":${s.crashes},""" +
            """"refused":[${s.refused.joinToString(",") { q(it) }}]}"""
    }

    /** Unreadable for any reason: the APK's tables, and the server is asked again. */
    private fun read(): State = runCatching {
        val m = MiniJson.parse(File(dir, STATE).readText()) as Map<*, *>
        fun release(key: String): TableRelease? = (m[key] as? Map<*, *>)?.let { r ->
            val tables = (r["tables"] as Map<*, *>).entries.mapNotNull { (id, k) ->
                val kept = k as Map<*, *>
                // Kept by another version of the app: this one may not have the table, or not read that layout.
                DataTable.of(id as String)?.takeIf { it.format == kept["format"] }?.let {
                    it to TableRelease.Kept(
                        kept["version"] as String,
                        kept["sha256"] as String,
                        kept["replaces"] as String?,
                    )
                }
            }
            TableRelease(r["issued_at"] as String, tables.toMap())
        }
        State(
            m["issued_at"] as String,
            release("active"),
            release("previous"),
            release("staged"),
            m["trial_until"] as Long,
            (m["crashes"] as Long).toInt(),
            (m["refused"] as List<*>).map { it as String },
        )
    }.getOrDefault(State())

    companion object {
        private const val STATE = "state.json"
        private const val MAX_CRASHES = 2
        private const val MAX_REFUSED = 8

        /** How long after a change two crashes are held against it. */
        private const val TRIAL_MS = 3 * 24 * 3_600_000L

        fun sha256(b: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    }
}
