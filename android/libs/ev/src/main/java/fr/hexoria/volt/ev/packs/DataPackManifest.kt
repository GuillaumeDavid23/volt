package fr.hexoria.volt.ev.packs

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** Kinds of search data packs, each with the pack schemas this app reads (docs/volt/DATA_PACKS.md). */
enum class DataPackKind(val id: String, val schemas: Set<Long>) {
    ADDRESSES("addresses", setOf(1L)),
    PLACES("places", setOf(1L)),
    ;

    companion object {
        fun of(id: String?): DataPackKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One pack offered by the static HTTPS server. [sourceDate] is the date of the source batch (BAN, Overture,
 * SIRENE), never a field-verification date; [generated] is when the pack was built.
 */
data class DataPackEntry(
    val kind: DataPackKind,
    val region: String,
    val schema: Long,
    val sourceDate: String,
    val generated: String,
    val url: String,
    /** Size and SHA-256 of the compressed file as downloaded. */
    val size: Long,
    val sha256: String,
    /** Size and SHA-256 of the SQLite file once decompressed: what is installed. */
    val installedSize: Long,
    val installedSha256: String,
) {
    /** Name of the installed file, the one the native search loads (see VoltPlacesStore). */
    val fileName: String get() = "${kind.id}-$region.sqlite"
}

/** The manifest of the data packs, independent of the maps (docs/volt/DATA_PACKS.md). */
data class DataPackManifest(val issuedAt: String, val packs: List<DataPackEntry>) {
    companion object {
        const val SCHEMA = 1L
        private val SHA256 = Regex("^[0-9a-f]{64}$")
        private val REGION = Regex("^[A-Z0-9-]{2,16}$")
        private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        /**
         * Parses a manifest. Throws [IllegalArgumentException] for anything malformed. Packs of an unknown kind
         * are skipped (a newer server may offer more), packs of a known kind are all kept, whatever their schema:
         * [DataPackPlan] decides what this app can read.
         */
        fun parse(json: String): DataPackManifest {
            val root = requireNotNull(MiniJson.parse(json) as? Map<*, *>) { "manifest is not an object" }
            require((root["schema"] as? Number)?.toLong() == SCHEMA) { "unknown manifest schema ${root["schema"]}" }
            val packs = root.list("packs").mapNotNull { p ->
                val m = requireNotNull(p as? Map<*, *>) { "pack is not an object" }
                DataPackKind.of(m["kind"] as? String)?.let { entry(it, m) }
            }
            val keys = packs.map { it.kind to it.region }
            require(keys.size == keys.toSet().size) { "two packs for the same kind and region" }
            return DataPackManifest(root.string("issued_at"), packs)
        }

        private fun entry(kind: DataPackKind, m: Map<*, *>): DataPackEntry {
            val url = m.string("url")
            require(url.startsWith("https://")) { "pack url must be https" }
            val region = m.string("region")
            require(REGION.matches(region)) { "bad region $region" }
            val sourceDate = m.string("source_date")
            require(DATE.matches(sourceDate)) { "bad source_date $sourceDate" }
            val size = m.long("size")
            val installedSize = m.long("installed_size")
            require(size > 0 && installedSize > 0) { "pack sizes must be positive" }
            return DataPackEntry(
                kind = kind,
                region = region,
                schema = m.long("schema"),
                sourceDate = sourceDate,
                generated = m["generated"] as? String ?: "",
                url = url,
                size = size,
                sha256 = sha(m["sha256"]),
                installedSize = installedSize,
                installedSha256 = sha(m["installed_sha256"]),
            )
        }

        private fun sha(v: Any?): String {
            val s = requireNotNull((v as? String)?.lowercase()) { "missing sha256" }
            require(SHA256.matches(s)) { "bad sha256 $v" }
            return s
        }

        private fun Map<*, *>.string(key: String): String = requireNotNull(this[key] as? String) { "missing $key" }

        private fun Map<*, *>.long(key: String): Long =
            requireNotNull((this[key] as? Number)?.toLong()) { "missing $key" }

        private fun Map<*, *>.list(key: String): List<*> = requireNotNull(this[key] as? List<*>) { "missing $key" }
    }
}

/** A pack already on the phone, as the native search describes it. */
data class InstalledDataPack(val kind: DataPackKind, val region: String, val sourceDate: String)

/** What to do with one pack of the manifest. */
sealed interface DataPackAction {
    val entry: DataPackEntry

    data class Download(override val entry: DataPackEntry, val replaces: InstalledDataPack?) : DataPackAction

    data class UpToDate(override val entry: DataPackEntry) : DataPackAction

    /** The server has a newer pack schema than this app reads: the installed pack stays. */
    data class NeedsAppUpdate(override val entry: DataPackEntry) : DataPackAction

    /** The installed pack is newer than the server's (a rollback on the server): never downgraded silently. */
    data class OlderThanInstalled(override val entry: DataPackEntry) : DataPackAction

    /** Download plus decompression would leave less than the reserve free. */
    data class NotEnoughSpace(override val entry: DataPackEntry, val neededBytes: Long) : DataPackAction

    /** Wi-Fi only is on and the phone is on a metered network. */
    data class WaitingForWifi(override val entry: DataPackEntry) : DataPackAction
}

/** What the phone looks like when the packs are checked. */
data class DataPackDevice(val freeBytes: Long, val metered: Boolean, val wifiOnly: Boolean)

/** Decides, without any I/O, what to download. Only packs of the regions the user chose are considered. */
object DataPackPlan {
    /** Free space kept for the maps and the system after a pack is installed. */
    const val RESERVE_BYTES = 200L * 1024 * 1024

    fun plan(
        manifest: DataPackManifest,
        regions: Set<String>,
        installed: List<InstalledDataPack>,
        device: DataPackDevice,
    ): List<DataPackAction> {
        var free = device.freeBytes
        return manifest.packs.filter { it.region in regions }.map { e ->
            val current = installed.firstOrNull { it.kind == e.kind && it.region == e.region }
            // The compressed file and the decompressed one coexist until the rename.
            val needed = e.size + e.installedSize
            when {
                e.schema !in e.kind.schemas -> DataPackAction.NeedsAppUpdate(e)

                current != null && current.sourceDate == e.sourceDate -> DataPackAction.UpToDate(e)

                current != null && current.sourceDate > e.sourceDate -> DataPackAction.OlderThanInstalled(e)

                device.metered && device.wifiOnly -> DataPackAction.WaitingForWifi(e)

                free - needed < RESERVE_BYTES -> DataPackAction.NotEnoughSpace(e, needed + RESERVE_BYTES - free)

                else -> {
                    free -= e.installedSize
                    DataPackAction.Download(e, current)
                }
            }
        }
    }
}
