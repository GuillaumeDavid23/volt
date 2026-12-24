package fr.hexoria.volt.ev.maps

import org.junit.Assert.assertEquals
import org.junit.Test

class NearbySectionsTest {
    private fun region(id: String, state: RegionState, km: Double) = RegionCandidate(id, id, km, state, 0)

    @Test
    fun sectionsFollowTheScreenOrderAndKeepTheDistanceOrder() {
        val regions = listOf(
            region("nord", RegionState.ABSENT, 0.0),
            region("somme", RegionState.INSTALLED, 5.0),
            region("oise", RegionState.OUTDATED, 20.0),
            region("aisne", RegionState.IN_QUEUE, 30.0),
            region("pas", RegionState.INSTALLED, 40.0),
        )
        val sections = NearbySections.of(regions)
        assertEquals(
            listOf(NearbySection.ON_PHONE, NearbySection.IN_PROGRESS, NearbySection.TO_DOWNLOAD),
            sections.map { it.first },
        )
        assertEquals(listOf("somme", "pas"), sections[0].second.map { it.id })
        assertEquals(listOf("aisne"), sections[1].second.map { it.id })
        assertEquals(listOf("nord", "oise"), sections[2].second.map { it.id })
    }

    @Test
    fun emptySectionsAreLeftOut() {
        val sections = NearbySections.of(listOf(region("nord", RegionState.ABSENT, 1.0)))
        assertEquals(listOf(NearbySection.TO_DOWNLOAD), sections.map { it.first })
        assertEquals(emptyList<Any>(), NearbySections.of(emptyList()))
    }
}
