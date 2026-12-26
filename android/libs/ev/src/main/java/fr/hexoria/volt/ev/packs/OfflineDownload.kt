package fr.hexoria.volt.ev.packs

/** Where the search files (addresses, places) of a region, or of several together, stand. */
enum class SearchPart {
    /** The server was not read yet for these regions. */
    CHECKING,
    DOWNLOADING,

    /** Every search file the server has for the region is on the phone. */
    READY,

    /** On the phone for some regions; the server has nothing for the others. */
    PARTIAL,

    /** The server has no search file for these regions: the map and its own search are all there is. */
    NONE,

    /** The server has files this phone does not have, and nothing brings them now. */
    AVAILABLE,
    WAITING_WIFI,
    NO_SPACE,

    /** Only for invited testers, and this phone has no access. */
    DENIED,

    /** The files are made for a newer version of the app. */
    NEEDS_UPDATE,

    /** Server or network down, or files refused by the checks of the app: asked again later. */
    UNREACHABLE,
    ;

    /** Nothing more will come without an action of the user. */
    val settled: Boolean
        get() = this == READY || this == PARTIAL || this == NONE || this == DENIED || this == NEEDS_UPDATE

    companion object {
        /** Files a region counts as its detailed search: the national index follows any region and is not one. */
        private fun files(actions: List<DataPackAction>, region: String) = actions.filter { a ->
            a.entry.kind != DataPackKind.PLACES_INDEX && a.entry.kind.schemas.isNotEmpty() && region in a.entry.mwm
        }

        /**
         * One region, from the plan of the packs once read: ready only when each of its files is on the phone. An
         * update that does not come leaves the search that is there. [installed]: ids of the packs of the phone.
         */
        fun ofRegion(
            actions: List<DataPackAction>,
            region: String,
            installed: Set<String> = emptySet(),
            running: Boolean = false,
        ): SearchPart {
            val files = files(actions, region)
            val missing = files.filterNot { it is DataPackAction.UpToDate || it.entry.id in installed }
            return when {
                files.isEmpty() -> NONE
                running && files.any { it is DataPackAction.Download } -> DOWNLOADING
                missing.isEmpty() -> READY
                missing.any { it is DataPackAction.Download } -> AVAILABLE
                missing.any { it is DataPackAction.WaitingForWifi } -> WAITING_WIFI
                missing.any { it is DataPackAction.NotEnoughSpace } -> NO_SPACE
                else -> NEEDS_UPDATE
            }
        }

        /** What is said of several regions at once: first what still moves, then what holds it up. */
        fun together(parts: Collection<SearchPart>): SearchPart = when {
            parts.isEmpty() -> NONE
            else -> URGENT.firstOrNull { it in parts } ?: parts.distinct().singleOrNull() ?: PARTIAL
        }

        private val URGENT =
            listOf(DOWNLOADING, CHECKING, UNREACHABLE, AVAILABLE, WAITING_WIFI, NO_SPACE, DENIED, NEEDS_UPDATE)
    }
}

/**
 * One download asked by the user: the maps of some regions and the search files that go with them, seen as one thing.
 * Saved as text, so that a killed app goes on with it.
 *
 * @param maps region id to the bytes its map needed when it joined the download.
 * @param paused regions the user paused. Another region asked for later never wakes them.
 */
data class OfflineJob(val maps: Map<String, Long> = emptyMap(), val paused: Set<String> = emptySet()) {
    /** The regions to go on with. */
    val active: Set<String> get() = maps.keys - paused

    /** [asked]: region id to bytes, asked for now, paused before or not. [left]: given up from another screen. */
    fun change(asked: Map<String, Long>, left: Set<String> = emptySet()): OfflineJob {
        val all = maps + asked.filterKeys { it !in maps } - left // the size known first stays
        return OfflineJob(all, paused.intersect(all.keys) - asked.keys)
    }

    fun encode(): String = (
        listOf(FORMAT) + maps.map { (id, bytes) -> "$bytes ${if (id in paused) PAUSED else ACTIVE} $id" }
        ).joinToString("\n")

    companion object {
        private const val FORMAT = "offline-2"
        private const val PAUSED = "paused"
        private const val ACTIVE = "active"

        /** Until December 2026: one pause for the whole download, then "bytes id" lines. */
        private const val FORMAT_1 = "offline-1"

        /** Null for no job, or a text this version cannot read: the maps already on the phone are not concerned. */
        fun decode(text: String?): OfflineJob? {
            val lines = text?.lines() ?: return null
            return when (lines.first()) {
                FORMAT -> decode2(lines.drop(1))
                FORMAT_1 -> decode1(lines.drop(1))
                else -> null
            }?.takeIf { it.maps.isNotEmpty() }
        }

        private fun decode2(lines: List<String>): OfflineJob? {
            val maps = mutableMapOf<String, Long>()
            val paused = mutableSetOf<String>()
            for (line in lines) {
                val (bytes, state, id) = line.split(' ', limit = 3).takeIf { it.size == 3 } ?: return null
                if (state != PAUSED && state != ACTIVE) return null
                maps[id] = bytes.toLongOrNull() ?: return null
                if (state == PAUSED) paused += id
            }
            return OfflineJob(maps, paused)
        }

        private fun decode1(lines: List<String>): OfflineJob? {
            val paused = lines.firstOrNull()?.toBooleanStrictOrNull() ?: return null
            val maps = lines.drop(1).associate { line ->
                val bytes = line.substringBefore(' ').toLongOrNull() ?: return null
                line.substringAfter(' ') to bytes
            }
            return OfflineJob(maps, if (paused) maps.keys else emptySet())
        }
    }
}

enum class OfflineStatus {
    RUNNING,
    PAUSED,

    /** Cut: goes on by itself when the server answers again. */
    INTERRUPTED,

    /** The server refuses the maps to this phone. */
    REFUSED,

    /** The maps are usable, the search files are still to come. */
    MAPS_READY,
    READY,
}

/** Where the map of a region stands on the phone. */
enum class MapPart {
    INSTALLED,

    /** Being downloaded, checked or queued. */
    ACTIVE,

    /** Neither here nor coming: cut, or paused. */
    MISSING,

    /** The phone is full: only the user can make room. */
    NO_SPACE,

    /** The phone cannot write its file: only the user can do something, no network brings it. */
    NOT_WRITTEN,
    REFUSED,
}

/** One region of the download, map and search file told apart. */
data class OfflineRegion(val id: String, val map: MapPart, val search: SearchPart, val paused: Boolean = false) {
    /** Nothing more to receive: a pause on it means nothing any more. */
    val done: Boolean get() = map == MapPart.INSTALLED && search.settled
}

/** What the search files of the job weigh, as far as known. */
data class SearchBytes(val done: Long = 0, val total: Long = 0)

/** The one progress shown to the user, maps and search files together. */
data class OfflineView(
    val status: OfflineStatus,
    val doneBytes: Long,
    val totalBytes: Long,
    val mapsReady: Int,
    val maps: Int,
    val search: SearchPart,
    val regions: List<OfflineRegion> = emptyList(),
) {
    /** Regions the server has no detailed search for. */
    val without: Set<String> get() = regions.filter { it.search == SearchPart.NONE }.map { it.id }.toSet()

    /** Regions held by the user, while others may go on. */
    val paused: Set<String> get() = regions.filter { it.paused && !it.done }.map { it.id }.toSet()

    private val going get() = regions.filter { !it.paused && !it.done }

    /** Something only the network or the server can give, to ask for again by itself. */
    val needsServer: Boolean
        get() = going.none { it.map == MapPart.ACTIVE || it.search == SearchPart.DOWNLOADING } && going.any {
            it.map == MapPart.MISSING ||
                it.search == SearchPart.UNREACHABLE || it.search == SearchPart.AVAILABLE
        }

    /** A map of the download cannot be written on the phone, and nothing else is moving. */
    val notWritten: Boolean
        get() = status == OfflineStatus.INTERRUPTED && going.any { it.map == MapPart.NOT_WRITTEN }

    /** The phone is too full for a map of the download, and nothing else is moving. */
    val noSpace: Boolean
        get() = status == OfflineStatus.INTERRUPTED && going.any { it.map == MapPart.NO_SPACE }

    /** Held up by the storage alone, map or search files: goes on once the user made room. */
    val needsSpace: Boolean
        get() = going.none { it.map == MapPart.ACTIVE || it.search == SearchPart.DOWNLOADING } &&
            going.any { it.map == MapPart.NO_SPACE || it.search == SearchPart.NO_SPACE }

    val needsWifi: Boolean get() = going.any { it.search == SearchPart.WAITING_WIFI }

    /** 0 to 100, and 100 only when there is nothing left to receive. */
    val percent: Int
        get() = when {
            status == OfflineStatus.READY -> FULL
            totalBytes <= 0 -> 0
            else -> (doneBytes * FULL / totalBytes).toInt().coerceIn(0, FULL - 1)
        }

    companion object {
        private const val FULL = 100

        /** [remaining]: bytes the maps of the job still need. */
        fun of(job: OfflineJob, regions: List<OfflineRegion>, remaining: Long, bytes: SearchBytes): OfflineView {
            val mapTotal = job.maps.values.sum()
            val mapDone = (mapTotal - remaining).coerceIn(0, mapTotal)
            // What is paused says nothing of what goes on, unless everything is.
            val told = regions.filterNot { it.paused }.ifEmpty { regions }
            return OfflineView(
                status(regions),
                mapDone + bytes.done.coerceIn(0, bytes.total),
                mapTotal + bytes.total,
                regions.count { it.map == MapPart.INSTALLED },
                regions.size,
                SearchPart.together(told.map { it.search }),
                regions,
            )
        }

        private fun status(regions: List<OfflineRegion>): OfflineStatus {
            val left = regions.filterNot { it.done }
            val going = left.filterNot { it.paused }
            val maps = going.filter { it.map != MapPart.INSTALLED }
            return when {
                left.isEmpty() -> OfflineStatus.READY

                going.isEmpty() -> OfflineStatus.PAUSED

                maps.any { it.map == MapPart.ACTIVE } -> OfflineStatus.RUNNING

                maps.isNotEmpty() && maps.all { it.map == MapPart.REFUSED } -> OfflineStatus.REFUSED

                maps.isNotEmpty() -> OfflineStatus.INTERRUPTED

                going.any { it.search == SearchPart.DOWNLOADING } -> OfflineStatus.RUNNING

                // « Maps ready » would forget the paused ones.
                left.any { it.map != MapPart.INSTALLED } -> OfflineStatus.PAUSED

                else -> OfflineStatus.MAPS_READY
            }
        }

        private const val FIRST_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 10 * 60_000L

        /** Wait before trying again by itself after [failures] failures in a row, a network change aside. */
        fun retryDelayMs(failures: Int): Long = (FIRST_RETRY_MS shl failures.coerceIn(0, 5)).coerceAtMost(MAX_RETRY_MS)
    }
}
