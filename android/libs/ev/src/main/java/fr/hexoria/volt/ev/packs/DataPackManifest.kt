package fr.hexoria.volt.ev.packs

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** Kinds of data packs, each with the pack schemas this app reads (docs/volt/DATA_CONTRACT.md §3). */
enum class DataPackKind(val id: String, val schemas: Set<Long>) {
    ADDRESSES("addresses", setOf(1L)),
    PLACES("places", setOf(1L, 2L)),

    /** OSM opening hours and car access points of the places pack of the same zone (ODbL, separate file). */
    PLACES_OSM("places-osm", setOf(2L)),

    /** National index of a country (communes, postcodes, brands): picks the maps to search. Shipped in the APK too. */
    PLACES_INDEX("places-index", setOf(1L)),
    CHARGERS("chargers", emptySet()),
    ;

    companion object {
        fun of(id: String?): DataPackKind? = entries.firstOrNull { it.id == id }
    }
}

/**
 * One file of a country manifest. [mwm] lists the map regions it covers: the user picks map regions, never
 * pack zones. [sourceDate] is the date of the source batch (BAN, Overture, IRVE), never a field-verification
 * date; [version] orders the releases of the same [id].
 */
data class DataPackEntry(
    val id: String,
    val kind: DataPackKind,
    val zones: List<String>,
    val mwm: List<String>,
    val schema: Long,
    val version: String,
    val sourceDate: String,
    val generated: String,
    val url: String,
    val gzip: Boolean,
    /** Size and SHA-256 of the file as downloaded. */
    val size: Long,
    val sha256: String,
    /** Size and SHA-256 of the installed file (the decompressed SQLite). */
    val installedSize: Long,
    val installedSha256: String,
    val license: String,
    val attribution: String,
    val requires: List<String> = emptyList(),
    val minApp: Long = 0,
) {
    /** Name of the installed file, the one the native search loads (see VoltPlacesStore). */
    val fileName: String get() = id.replace('/', '-') + ".sqlite"
}

/** The packs of one country (docs/volt/DATA_CONTRACT.md §3). */
data class DataPackManifest(val country: String, val issuedAt: String, val files: List<DataPackEntry>) {
    companion object {
        const val SCHEMA = 2L
        private val SHA256 = Regex("^[0-9a-f]{64}$")
        private val ZONE = Regex("^[A-Z]{2}(-[A-Z0-9]{1,3})?$")
        private val ID = Regex("^[a-z]+(-[a-z]+)*/[A-Z0-9+-]{2,40}$")
        private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        /**
         * Parses a country manifest. Throws [IllegalArgumentException] for anything malformed. Files of an unknown
         * kind are skipped (a newer server may offer more); files of a known kind are all kept, whatever their
         * schema: [DataPackPlan] decides what this app can read.
         */
        fun parse(json: String, allowTestHost: Boolean = false): DataPackManifest {
            val root = requireNotNull(MiniJson.parse(json) as? Map<*, *>) { "manifest is not an object" }
            require((root["schema"] as? Number)?.toLong() == SCHEMA) { "unknown manifest schema ${root["schema"]}" }
            val files = root.list("files").mapNotNull { p ->
                val m = requireNotNull(p as? Map<*, *>) { "file is not an object" }
                DataPackKind.of(m["kind"] as? String)?.let { entry(it, m, allowTestHost) }
            }
            val ids = files.map { it.id }
            require(ids.size == ids.toSet().size) { "two files with the same id" }
            return DataPackManifest(root.string("country"), root.string("issued_at"), files)
        }

        private fun entry(kind: DataPackKind, m: Map<*, *>, allowTestHost: Boolean): DataPackEntry {
            val id = m.string("id")
            require(ID.matches(id) && id.startsWith(kind.id + "/")) { "bad id $id" }
            val zones = m.strings("zones")
            require(zones.isNotEmpty() && zones.all { ZONE.matches(it) }) { "bad zones $zones" }
            val mwm = m.strings("mwm")
            require(mwm.isNotEmpty()) { "$id covers no map region" }
            val sourceDate = m.string("source_date")
            require(DATE.matches(sourceDate)) { "bad source_date $sourceDate" }
            val compression = m["compression"] as? String ?: "gzip"
            require(compression == "gzip" || compression == "none") { "unsupported compression $compression" }
            val size = m.long("size")
            val installedSize = m.long("installed_size")
            require(size > 0 && installedSize > 0) { "file sizes must be positive" }
            return DataPackEntry(
                id = id,
                kind = kind,
                zones = zones,
                mwm = mwm,
                schema = m.long("format_schema"),
                version = m.string("version"),
                sourceDate = sourceDate,
                generated = m["generated"] as? String ?: "",
                url = https(m.string("url"), allowTestHost),
                gzip = compression == "gzip",
                size = size,
                sha256 = sha(m["sha256"]),
                installedSize = installedSize,
                installedSha256 = sha(m["installed_sha256"]),
                license = m.string("license"),
                attribution = m.string("attribution"),
                requires = (m["requires"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
                minApp = (m["min_app"] as? Number)?.toLong() ?: 0,
            )
        }

        /** The emulator's host (10.0.2.2) is only for test builds: the local campaign of docs/volt/DATA_PACKS.md. */
        internal fun https(url: String, allowTestHost: Boolean = false): String {
            val ok = url.startsWith("https://") || (allowTestHost && url.startsWith("http://10.0.2.2:"))
            require(ok) { "url must be https: $url" }
            return url
        }

        internal fun sha(v: Any?): String {
            val s = requireNotNull((v as? String)?.lowercase()) { "missing sha256" }
            require(SHA256.matches(s)) { "bad sha256 $v" }
            return s
        }

        internal fun Map<*, *>.string(key: String): String = requireNotNull(this[key] as? String) { "missing $key" }

        internal fun Map<*, *>.long(key: String): Long =
            requireNotNull((this[key] as? Number)?.toLong()) { "missing $key" }

        internal fun Map<*, *>.list(key: String): List<*> = requireNotNull(this[key] as? List<*>) { "missing $key" }

        private fun Map<*, *>.strings(key: String): List<String> = list(key).map {
            requireNotNull(it as? String) { "$key holds a non-string" }
        }
    }
}

/**
 * The root catalog (docs/volt/DATA_CONTRACT.md §3): the map release, read by the Organic Maps storage, and the
 * pack manifest of each country. One entry point for every offline data type.
 */
data class DataCatalog(val issuedAt: String, val maps: MapsRelease?, val packs: List<CountryManifestRef>) {
    data class MapsRelease(val version: Long, val sourceDate: String, val countriesUrl: String, val sha256: String)

    /** [mwmRoots]: top nodes of the Organic Maps region tree the country covers ("France"). */
    data class CountryManifestRef(
        val country: String,
        val mwmRoots: List<String>,
        val url: String,
        val sha256: String,
        val size: Long,
    ) {
        fun covers(region: String): Boolean = mwmRoots.any { region == it || region.startsWith(it + "_") }
    }

    /** Country manifests worth fetching for the map regions the user has. */
    fun manifestsFor(regions: Set<String>): List<CountryManifestRef> =
        packs.filter { ref -> regions.any { ref.covers(it) } }

    companion object {
        private val COUNTRY = Regex("^[A-Z]{2}$")

        fun parse(json: String, allowTestHost: Boolean = false): DataCatalog = with(DataPackManifest) {
            val root = requireNotNull(MiniJson.parse(json) as? Map<*, *>) { "catalog is not an object" }
            require((root["schema"] as? Number)?.toLong() == DataPackManifest.SCHEMA) {
                "unknown catalog schema ${root["schema"]}"
            }
            val maps = (root["maps"] as? Map<*, *>)?.let { m ->
                val countries = requireNotNull(m["countries"] as? Map<*, *>) { "missing maps.countries" }
                val version = m.long("version")
                require(version in 100_101..991_231) { "map version must be YYMMDD: $version" }
                MapsRelease(
                    version,
                    m.string("source_date"),
                    https(countries.string("url"), allowTestHost),
                    sha(countries["sha256"]),
                )
            }
            val packs = root.list("packs").map { p ->
                val m = requireNotNull(p as? Map<*, *>) { "pack manifest ref is not an object" }
                val country = m.string("country")
                require(COUNTRY.matches(country)) { "bad country $country" }
                val roots = m.list("mwm_roots").filterIsInstance<String>()
                require(roots.isNotEmpty()) { "$country has no mwm_roots" }
                CountryManifestRef(
                    country,
                    roots,
                    https(m.string("url"), allowTestHost),
                    sha(m["sha256"]),
                    m.long("size"),
                )
            }
            require(packs.map { it.country }.toSet().size == packs.size) { "two manifests for one country" }
            DataCatalog(root.string("issued_at"), maps, packs)
        }
    }
}

/** A pack already on the phone, as the native search describes it. */
data class InstalledDataPack(val id: String, val version: String) {
    companion object {
        private val LEGACY_REGION = Regex("^([A-Z]{2})((?:-\\d{2}){2,})$")

        /** Manifest id of a pack from its meta kind and region, as tools/volt/packs/make_manifest.py builds it. */
        fun idOf(kind: String, region: String): String {
            val legacy = LEGACY_REGION.matchEntire(region)
            val zones = legacy?.let { m -> m.groupValues[2].drop(1).split('-').map { m.groupValues[1] + "-" + it } }
                ?: region.split(',', '+')
            return kind + "/" + zones.joinToString("+")
        }
    }
}

/** What to do with one file of the manifests. */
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
data class DataPackDevice(
    val freeBytes: Long,
    val metered: Boolean,
    val wifiOnly: Boolean,
    val appVersionCode: Long = Long.MAX_VALUE,
)

/**
 * Decides, without any I/O, what to download for the map regions the user has. A file listed by several regions
 * or several manifests is planned once (docs/volt/DATA_CONTRACT.md §4).
 */
object DataPackPlan {
    /** Free space kept for the maps and the system after a pack is installed. */
    const val RESERVE_BYTES = 200L * 1024 * 1024

    /**
     * Files of [manifests] covering at least one of [regions], each id once. A companion ([DataPackEntry.requires],
     * the OSM file of a places pack) only comes with its core file: it is removed with it too ([unused]).
     */
    fun wanted(manifests: List<DataPackManifest>, regions: Set<String>): List<DataPackEntry> {
        val covering = manifests.flatMap { it.files }.filter { f -> f.mwm.any { it in regions } }.distinctBy { it.id }
        val ids = covering.map { it.id }.toSet()
        return covering.filter { f -> f.requires.all { it in ids } }
    }

    /**
     * An installed places pack is known by the time it was generated, an address pack by the day of its data: each is
     * compared with the same field of the manifest (a pack rebuilt the same day, `2026-12-21.2`, is newer).
     */
    private fun order(installed: InstalledDataPack, e: DataPackEntry): Int =
        installed.version.compareTo(if ('T' in installed.version && 'T' in e.generated) e.generated else e.version)

    /** The server has addresses or places for at least one of [regions]; the national index alone is not a search. */
    fun hasSearch(manifests: List<DataPackManifest>, regions: Set<String>): Boolean =
        wanted(manifests, regions).any { it.kind != DataPackKind.PLACES_INDEX }

    /** Files [regions] need and the phone does not have, or has in another version, whatever network or space allow. */
    fun missing(
        manifests: List<DataPackManifest>,
        regions: Set<String>,
        installed: List<InstalledDataPack>,
    ): List<DataPackEntry> = wanted(manifests, regions).filter { e ->
        val current = installed.firstOrNull { it.id == e.id }
        e.schema in e.kind.schemas && (current == null || order(current, e) < 0)
    }

    /** The downloaded file and the decompressed one coexist until the rename. */
    private fun needed(e: DataPackEntry) = if (e.gzip) e.size + e.installedSize else e.size

    /** The phone keeps [RESERVE_BYTES] free while [e] is installed. */
    fun fits(e: DataPackEntry, freeBytes: Long): Boolean = freeBytes - needed(e) >= RESERVE_BYTES

    fun plan(
        manifests: List<DataPackManifest>,
        regions: Set<String>,
        installed: List<InstalledDataPack>,
        device: DataPackDevice,
    ): List<DataPackAction> {
        var free = device.freeBytes
        return wanted(manifests, regions).map { e ->
            val current = installed.firstOrNull { it.id == e.id }
            val needed = needed(e)
            when {
                e.schema !in e.kind.schemas || e.minApp > device.appVersionCode -> DataPackAction.NeedsAppUpdate(e)

                current != null && order(current, e) == 0 -> DataPackAction.UpToDate(e)

                current != null && order(current, e) > 0 -> DataPackAction.OlderThanInstalled(e)

                device.metered && device.wifiOnly -> DataPackAction.WaitingForWifi(e)

                !fits(e, free) -> DataPackAction.NotEnoughSpace(e, needed + RESERVE_BYTES - free)

                else -> {
                    free -= e.installedSize
                    DataPackAction.Download(e, current)
                }
            }
        }
    }

    /**
     * Installed packs the server manages but no chosen region needs any more. A pack imported from a file (not in
     * any manifest) is never listed: the user removes it by hand.
     */
    fun unused(
        manifests: List<DataPackManifest>,
        regions: Set<String>,
        installed: List<InstalledDataPack>,
    ): List<InstalledDataPack> {
        val known = manifests.flatMap { m -> m.files.map { it.id } }.toSet()
        val keep = wanted(manifests, regions).map { it.id }.toSet()
        return installed.filter { it.id in known && it.id !in keep }
    }
}
