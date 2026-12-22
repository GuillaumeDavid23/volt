package fr.hexoria.volt.ev.packs

import fr.hexoria.volt.ev.packs.PackImport.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackImportTest {
    private val newer = "2026-12-22T08:00:00Z"
    private val older = "2026-12-20T08:00:00Z"

    @Test
    fun outcomes() {
        assertEquals(Outcome.NEW, PackImport.outcome(newer, "aa", null, null))
        assertEquals(Outcome.SAME, PackImport.outcome(newer, "AA", newer, "aa"))
        assertEquals(Outcome.REPLACES, PackImport.outcome(newer, "bb", older, "aa"))
        assertEquals(Outcome.SAME_DATE, PackImport.outcome(newer, "bb", newer, "aa"))
        assertEquals(Outcome.REPLACES, PackImport.outcome(newer, "bb", null, "aa"))
        // Campaign case 04: an older file never replaces a newer one silently.
        assertEquals(Outcome.OLDER, PackImport.outcome(older, "bb", newer, "aa"))
    }

    @Test
    fun schemaNewerThanTheApp() {
        assertTrue(PackImport.needsAppUpdate("places", 99))
        assertTrue(PackImport.needsAppUpdate("addresses", 2))
        assertFalse(PackImport.needsAppUpdate("places", 2))
        assertFalse(PackImport.needsAppUpdate("unknown", 99))
        assertFalse(PackImport.needsAppUpdate("places", null))
    }
}

class PackLayersTest {
    @Test
    fun aLayerNeedsItsCoreOfTheSameBuild() {
        assertEquals(PackLayers.Problem.NO_CORE, PackLayers.problem(false, null, null))
        assertEquals(null, PackLayers.problem(true, null, null))
        assertEquals(null, PackLayers.problem(true, "q3h-1", "q3h-1"))
        assertEquals(PackLayers.Problem.OTHER_BUILD, PackLayers.problem(true, "q3h-1", "q3h-2"))
        assertEquals(PackLayers.Problem.OTHER_BUILD, PackLayers.problem(true, "q3h-1", null))
    }

    @Test
    fun packsWithoutBuildAreMatchedByVersionAndSourceDate() {
        val q3gCore = PackLayers.identity(null, "2026-12-21", "2026-12-16")
        val q3gLayer = PackLayers.identity(null, "2026-12-21", "2026-12-16")
        val olderLayer = PackLayers.identity(null, "2026-12-19", "2026-12-16")
        assertEquals(null, PackLayers.problem(true, q3gCore, q3gLayer))
        assertEquals(PackLayers.Problem.OTHER_BUILD, PackLayers.problem(true, q3gCore, olderLayer))
        assertEquals(PackLayers.Problem.OTHER_BUILD, PackLayers.problem(true, "q3h-1", q3gLayer))
        assertEquals("q3h-1", PackLayers.identity("q3h-1", "2026-12-21", "2026-12-16"))
        assertEquals(null, PackLayers.identity(null, null, null))
    }
}
