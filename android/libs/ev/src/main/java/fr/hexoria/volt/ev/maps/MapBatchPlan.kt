package fr.hexoria.volt.ev.maps

/** What the device already has for a region, as reported by the map storage. */
enum class RegionState { ABSENT, OUTDATED, INSTALLED, IN_QUEUE }

enum class NetworkKind { WIFI, MOBILE, OFFLINE }

data class RegionCandidate(
    val id: String,
    val name: String,
    /** Infinite for a region wanted wherever the phone is: named by the invitation, or a map to update. */
    val distanceKm: Double,
    val state: RegionState,
    /** Bytes still to download for this region (0 when installed or queued). */
    val downloadBytes: Long,
)

/**
 * A batch the user confirms before anything is downloaded. Nothing here starts a download:
 * the screen shows the plan and the user presses the button.
 */
data class MapBatchPlan(
    val offered: List<RegionCandidate>,
    val selected: List<RegionCandidate>,
    val totalBytes: Long,
    val freeBytesAfter: Long,
    val blocker: Blocker?,
    /** True when the batch would use mobile data: the confirmation repeats the total. */
    val usesMobileData: Boolean,
    /**
     * Limits the batch goes past. They are not blockers: a long holiday trip may need more, so the user
     * confirms them explicitly in a second step. Storage and network checks are never overridable.
     */
    val overLimits: Set<OverLimit>,
) {
    enum class Blocker { NOTHING_SELECTED, NOT_ENOUGH_SPACE, OFFLINE }

    enum class OverLimit { REGIONS, SIZE }

    val canDownload: Boolean get() = blocker == null
}

object MapBatchPlanner {
    /** Above these, a second explicit confirmation is required (not a hard cap). */
    const val MAX_REGIONS = 10
    const val MAX_BYTES = 1_000_000_000L

    /** Space kept free after the batch: the engine needs room to unpack and to update maps. */
    const val FREE_SPACE_MARGIN_BYTES = 500_000_000L

    /** Regions worth offering: missing or outdated ones, nearest first. */
    fun offer(candidates: List<RegionCandidate>): List<RegionCandidate> =
        candidates.filter { it.state == RegionState.ABSENT || it.state == RegionState.OUTDATED }
            .sortedWith(compareBy({ it.distanceKm }, { it.id }))

    /** Initial ticks: every offered region, the user unticks what they do not want. */
    fun defaultSelection(offered: List<RegionCandidate>): Set<String> = offered.map { it.id }.toSet()

    fun plan(
        candidates: List<RegionCandidate>,
        selectedIds: Set<String>,
        freeBytes: Long,
        network: NetworkKind,
    ): MapBatchPlan {
        val offered = offer(candidates)
        val selected = offered.filter { it.id in selectedIds }
        val total = selected.sumOf { it.downloadBytes }
        val freeAfter = freeBytes - total
        val blocker = when {
            selected.isEmpty() -> MapBatchPlan.Blocker.NOTHING_SELECTED
            freeAfter < FREE_SPACE_MARGIN_BYTES -> MapBatchPlan.Blocker.NOT_ENOUGH_SPACE
            network == NetworkKind.OFFLINE -> MapBatchPlan.Blocker.OFFLINE
            else -> null
        }
        return MapBatchPlan(
            offered = offered,
            selected = selected,
            totalBytes = total,
            freeBytesAfter = freeAfter,
            blocker = blocker,
            // Mobile data and roaming are not decided here: the app's data policy asks or refuses next.
            usesMobileData = network == NetworkKind.MOBILE,
            overLimits = buildSet {
                if (selected.size > MAX_REGIONS) add(MapBatchPlan.OverLimit.REGIONS)
                if (total > MAX_BYTES) add(MapBatchPlan.OverLimit.SIZE)
            },
        )
    }
}
