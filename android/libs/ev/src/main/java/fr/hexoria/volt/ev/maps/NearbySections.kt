package fr.hexoria.volt.ev.maps

/** Sections of the "maps around you" screen, in display order. */
enum class NearbySection { ON_PHONE, IN_PROGRESS, TO_DOWNLOAD }

object NearbySections {
    fun sectionOf(state: RegionState): NearbySection = when (state) {
        RegionState.INSTALLED -> NearbySection.ON_PHONE
        RegionState.IN_QUEUE -> NearbySection.IN_PROGRESS
        RegionState.ABSENT, RegionState.OUTDATED -> NearbySection.TO_DOWNLOAD
    }

    /** Non-empty sections in display order; each keeps the regions' order (nearest first). */
    fun of(regions: List<RegionCandidate>): List<Pair<NearbySection, List<RegionCandidate>>> {
        val grouped = regions.groupBy { sectionOf(it.state) }
        return NearbySection.entries.mapNotNull { section -> grouped[section]?.let { section to it } }
    }
}
