package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.packs.DataPackManifest
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.security.MessageDigest

/** One file of a [TableManifest]. [version] is its date, with « .N » for another file of the same day. */
data class TableEntry(
    val table: DataTable,
    val version: String,
    val url: String,
    val gzip: Boolean,
    val size: Long,
    val sha256: String,
    /** Of the file as kept on the phone, once decompressed. */
    val installedSize: Long,
    val installedSha256: String,
    /** The file of the APK is wrong up to this version: replaced even by an older one. */
    val replaces: String? = null,
) {
    /** The server's file rather than the APK's, whose version is [bundled] (null: the APK has none). */
    fun over(bundled: String?): Boolean =
        bundled == null || version > bundled || (replaces != null && bundled <= replaces)
}

/**
 * What the server publishes for the national tables: a pack manifest (docs/volt/DATA_CONTRACT.md §3) of the pseudo
 * country [COUNTRY], signed, published, checked and rolled back on the server by the same tools as the packs. It is the
 * whole state wanted on the phones: a table it does not list is the one of the APK.
 */
data class TableManifest(
    val issuedAt: String,
    /** Share of the phones, 0 to 100, that take it. */
    val rollout: Int,
    val entries: List<TableEntry>,
    /** Known tables in a layout, or for a version of the app, that this one is too old for. */
    val needNewerApp: List<DataTable>,
) {
    companion object {
        /** ISO 3166 keeps XA to XZ for private use. */
        const val COUNTRY = "XV"
        const val PATH = "packs/$COUNTRY/manifest.json"
        private const val KIND = "tables/"
        private const val ALL = 100L

        /** A table is read in memory: nothing published comes near this. */
        const val MAX_BYTES = 16L * 1024 * 1024
        private val ISSUED = Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z$")
        private val VERSION = Regex("^\\d{4}-\\d{2}-\\d{2}(\\.\\d)?$")

        /** Throws [IllegalArgumentException] for anything malformed; tables of a newer app are skipped. */
        fun parse(json: String, appVersion: Long, allowTestHost: Boolean = false): TableManifest =
            with(DataPackManifest) {
                val root = requireNotNull(MiniJson.parse(json) as? Map<*, *>) { "manifest is not an object" }
                require((root["schema"] as? Number)?.toLong() == SCHEMA) { "unknown schema ${root["schema"]}" }
                // The same key signs the packs of the countries.
                require(root.string("country") == COUNTRY) { "not the national tables" }
                val issued = root.string("issued_at")
                require(ISSUED.matches(issued)) { "bad issued_at $issued" }
                val rollout = if ("rollout" in root) root.long("rollout") else ALL
                require(rollout in 0..ALL) { "bad rollout $rollout" }
                val known = root.list("files").mapNotNull { f ->
                    val m = requireNotNull(f as? Map<*, *>) { "file is not an object" }
                    DataTable.of(m.string("id").removePrefix(KIND))?.let { it to m }
                }
                require(known.map { it.first }.toSet().size == known.size) { "a table is listed twice" }
                val (readable, newer) = known.partition { (t, m) ->
                    m.long("format_schema") == t.format && ((m["min_app"] as? Number)?.toLong() ?: 0) <= appVersion
                }
                TableManifest(
                    issued,
                    rollout.toInt(),
                    readable.map { (t, m) -> entry(t, m, allowTestHost) },
                    newer.map { it.first },
                )
            }

        private fun entry(table: DataTable, m: Map<*, *>, allowTestHost: Boolean) = with(DataPackManifest) {
            val compression = m.string("compression")
            require(compression == "gzip" || compression == "none") { "unsupported compression $compression" }
            val size = m.long("size")
            val installedSize = m.long("installed_size")
            require(size in 1..MAX_BYTES && installedSize in 1..MAX_BYTES) { "bad size of ${table.id}" }
            val version = m.string("version")
            val replaces = m["replaces"] as? String
            require(VERSION.matches(version) && replaces?.let(VERSION::matches) != false) { "bad version $version" }
            TableEntry(
                table,
                version,
                https(m.string("url"), allowTestHost),
                compression == "gzip",
                size,
                sha(m["sha256"]),
                installedSize,
                sha(m["installed_sha256"]),
                replaces,
            )
        }
    }
}

/** Places of a phone in the progressive releases, from a random number that never leaves it. */
class RolloutBucket(private val phone: String) {
    /** 0 to 99, always the same for [what], unrelated from one release or feature to the next. */
    fun of(what: String): Int {
        val h = MessageDigest.getInstance("SHA-256").digest("$phone:$what".toByteArray())
        return (((h[0].toInt() and 0xff) shl 8) or (h[1].toInt() and 0xff)) % 100
    }
}
