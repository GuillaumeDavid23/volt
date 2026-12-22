package fr.hexoria.volt.ev.packs

import org.junit.Assert.assertEquals
import org.junit.Test

class DataPackGroupsTest {
    private fun entry(id: String, requires: List<String> = emptyList()) = DataPackEntry(
        id = id, kind = DataPackKind.of(id.substringBefore('/'))!!, zones = listOf(id.substringAfter('/')),
        mwm = emptyList(), schema = 2, version = "v", sourceDate = "d", generated = "g", url = "u", gzip = true,
        size = 1, sha256 = "s", installedSize = 1, installedSha256 = "s", license = "x", attribution = "x",
        requires = requires,
    )

    @Test
    fun aCoreAndItsLayerGoTogetherOtherPacksAlone() {
        val core80 = entry("places/FR-80")
        val layer80 = entry("places-osm/FR-80", listOf("places/FR-80"))
        val layer62 = entry("places-osm/FR-62", listOf("places/FR-62"))
        val core62 = entry("places/FR-62")
        val groups = DataPackGroups.of(listOf(layer80, core80, layer62))
        assertEquals(listOf(listOf(core80, layer80), listOf(layer62)), groups)
        assertEquals(listOf(listOf(core62, layer62)), DataPackGroups.of(listOf(layer62, core62)))
    }
}
