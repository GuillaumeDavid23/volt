package fr.hexoria.volt.ev.packs

/** Where the search files (addresses, places) of the regions of a download stand. */
enum class SearchPart {
    /** The server was not read yet for these regions. */
    CHECKING,
    DOWNLOADING,
    READY,

    /** The server has no search file for these regions: the map and its own search are all there is. */
    NONE,
    WAITING_WIFI,
    NO_SPACE,

    /** Only for invited testers, and this phone has no access. */
    DENIED,

    /** Server or network down: asked again later. */
    UNREACHABLE,
    ;

    /** Nothing more will come without an action of the user. */
    val settled: Boolean get() = this == READY || this == NONE || this == DENIED

    companion object {
        /** From the plan of the packs, once read. The national index follows any region: it says nothing here. */
        fun of(actions: List<DataPackAction>, regions: Set<String>): SearchPart {
            val here = actions.filter { a ->
                a.entry.kind != DataPackKind.PLACES_INDEX && a.entry.mwm.any { it in regions }
            }
            return when {
                here.isEmpty() -> NONE
                here.any { it is DataPackAction.Download } -> DOWNLOADING
                here.any { it is DataPackAction.WaitingForWifi } -> WAITING_WIFI
                here.any { it is DataPackAction.NotEnoughSpace } -> NO_SPACE
                else -> READY
            }
        }
    }
}

/**
 * One download asked by the user: the maps of some regions and the search files that go with them, seen as one thing.
 * Saved as text, so that a killed app goes on with it.
 *
 * @param maps region id to the bytes its map needed when it joined the download.
 */
data class OfflineJob(val maps: Map<String, Long> = emptyMap(), val paused: Boolean = false) {
    fun encode(): String =
        (listOf(FORMAT, paused.toString()) + maps.map { (id, bytes) -> "$bytes $id" }).joinToString("\n")

    companion object {
        private const val FORMAT = "offline-1"

        /** Null for no job, or a text this version cannot read: the maps already on the phone are not concerned. */
        fun decode(text: String?): OfflineJob? {
            val lines = text?.lines() ?: return null
            if (lines.size < 2 || lines[0] != FORMAT) return null
            val maps = lines.drop(2).associate { line ->
                val bytes = line.substringBefore(' ').toLongOrNull() ?: return null
                line.substringAfter(' ') to bytes
            }
            return OfflineJob(maps, lines[1].toBooleanStrictOrNull() ?: return null).takeIf { maps.isNotEmpty() }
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

/** What the phone knows of its maps right now. */
data class MapsPart(
    val remainingBytes: Long,
    val ready: Int,
    /** Being downloaded, checked or queued. */
    val active: Int = 0,
    val denied: Boolean = false,
)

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
) {
    /** 0 to 100, and 100 only when there is nothing left to receive. */
    val percent: Int
        get() = when {
            status == OfflineStatus.READY -> FULL
            totalBytes <= 0 -> 0
            else -> (doneBytes * FULL / totalBytes).toInt().coerceIn(0, FULL - 1)
        }

    companion object {
        private const val FULL = 100

        fun of(job: OfflineJob, maps: MapsPart, search: SearchPart, bytes: SearchBytes): OfflineView {
            val mapTotal = job.maps.values.sum()
            val mapDone = (mapTotal - maps.remainingBytes).coerceIn(0, mapTotal)
            val mapsReady = maps.ready >= job.maps.size
            val status = when {
                mapsReady && search.settled -> OfflineStatus.READY

                job.paused -> OfflineStatus.PAUSED

                maps.denied && !mapsReady && maps.active == 0 -> OfflineStatus.REFUSED

                mapsReady && search != SearchPart.DOWNLOADING && search != SearchPart.CHECKING ->
                    OfflineStatus.MAPS_READY

                !mapsReady && maps.active == 0 -> OfflineStatus.INTERRUPTED

                else -> OfflineStatus.RUNNING
            }
            return OfflineView(
                status,
                mapDone + bytes.done.coerceIn(0, bytes.total),
                mapTotal + bytes.total,
                maps.ready.coerceAtMost(job.maps.size),
                job.maps.size,
                search,
            )
        }

        private const val FIRST_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 10 * 60_000L

        /** Wait before trying again by itself after [failures] failures in a row, a network change aside. */
        fun retryDelayMs(failures: Int): Long = (FIRST_RETRY_MS shl failures.coerceIn(0, 5)).coerceAtMost(MAX_RETRY_MS)
    }
}
