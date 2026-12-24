package fr.hexoria.volt.ev.packs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadTest {
    private val somme = "France_Picardy_Somme"
    private val oise = "France_Picardy_Oise"
    private val job = OfflineJob(mapOf(somme to 60L, oise to 30L))

    private fun entry(kind: DataPackKind, mwm: String, version: String = "2026-12-21", id: String = kind.name) =
        DataPackEntry(
            id = id, kind = kind, zones = listOf("FR-80"), mwm = listOf(mwm), schema = kind.schemas.first(),
            version = version, sourceDate = "2026-12-20", generated = "2026-12-21T07:50:26Z",
            url = "https://volt.hexoria.fr/x.gz", gzip = true, size = 10, sha256 = "", installedSize = 20,
            installedSha256 = "", license = "x", attribution = "x",
        )

    @Suppress("LongParameterList")
    private fun view(
        remaining: Long,
        ready: Int,
        search: SearchPart,
        active: Int = 0,
        paused: Boolean = false,
        denied: Boolean = false,
        bytes: SearchBytes = SearchBytes(),
    ) = OfflineView.of(job.copy(paused = paused), MapsPart(remaining, ready, active, denied), search, bytes)

    @Test
    fun aJobSurvivesTheEndOfTheAppAndAForeignTextIsIgnored() {
        assertEquals(job, OfflineJob.decode(job.encode()))
        assertEquals(job.copy(paused = true), OfflineJob.decode(job.copy(paused = true).encode()))
        val spaced = OfflineJob(mapOf("US_New York_East" to 5L))
        assertEquals(spaced, OfflineJob.decode(spaced.encode()))
        for (text in listOf(null, "", "offline-2\nfalse\n5 x", "offline-1\nmaybe\n5 x", "offline-1\nfalse\nx 5")) {
            assertNull(OfflineJob.decode(text))
        }
        assertNull(OfflineJob.decode(OfflineJob().encode()))
    }

    @Test
    fun oneProgressCountsMapsAndSearchTogether() {
        val v = view(45, 1, SearchPart.DOWNLOADING, active = 1, bytes = SearchBytes(5, 10))
        assertEquals(OfflineStatus.RUNNING, v.status)
        assertEquals(50, v.doneBytes)
        assertEquals(100, v.totalBytes)
        assertEquals(50, v.percent)
    }

    @Test
    fun hundredPercentMeansThereIsNothingLeftToReceive() {
        assertEquals(99, view(0, 1, SearchPart.READY, active = 1, bytes = SearchBytes(10, 10)).percent)
        val done = view(0, 2, SearchPart.READY, bytes = SearchBytes(10, 10))
        assertEquals(OfflineStatus.READY to 100, done.status to done.percent)
    }

    @Test
    fun theSearchNeverHoldsTheMaps() {
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.DENIED).status)
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.NONE).status)
        for (s in listOf(SearchPart.CHECKING, SearchPart.UNREACHABLE, SearchPart.WAITING_WIFI, SearchPart.NO_SPACE)) {
            assertEquals(OfflineStatus.MAPS_READY, view(0, 2, s).status)
            assertEquals(OfflineStatus.RUNNING, view(50, 0, s, active = 1).status)
        }
        assertEquals(OfflineStatus.RUNNING, view(0, 2, SearchPart.DOWNLOADING).status)
    }

    @Test
    fun aCutAPauseAndARefusalAreToldApart() {
        assertEquals(OfflineStatus.INTERRUPTED, view(50, 0, SearchPart.READY).status)
        assertEquals(OfflineStatus.PAUSED, view(50, 0, SearchPart.UNREACHABLE, paused = true).status)
        assertEquals(OfflineStatus.REFUSED, view(50, 0, SearchPart.DENIED, denied = true).status)
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.READY, paused = true).status)
    }

    @Test
    fun retriesAreFurtherAndFurtherApart() {
        assertEquals(30_000, OfflineView.retryDelayMs(0))
        assertEquals(60_000, OfflineView.retryDelayMs(1))
        assertEquals(600_000, OfflineView.retryDelayMs(50))
    }

    @Test
    fun theNationalIndexAloneIsNotADetailedSearch() {
        val index = entry(DataPackKind.PLACES_INDEX, somme)
        val places = entry(DataPackKind.PLACES, somme)
        assertEquals(SearchPart.NONE, SearchPart.of(listOf(DataPackAction.UpToDate(index)), setOf(somme)))
        val both = listOf(DataPackAction.UpToDate(index), DataPackAction.Download(places, null))
        assertEquals(SearchPart.DOWNLOADING, SearchPart.of(both, setOf(somme)))
        assertEquals(SearchPart.NONE, SearchPart.of(both, setOf(oise)))
        assertFalse(DataPackPlan.hasSearch(listOf(manifest(index)), setOf(somme)))
        assertTrue(DataPackPlan.hasSearch(listOf(manifest(index, places)), setOf(somme)))
    }

    @Test
    fun theSearchIsReadyOnlyWhenEachRegionHasIt() {
        val here = DataPackAction.UpToDate(entry(DataPackKind.PLACES, somme))
        val both = setOf(somme, oise)
        assertEquals(SearchPart.READY, SearchPart.of(listOf(here), setOf(somme)))
        assertEquals(SearchPart.PARTIAL, SearchPart.of(listOf(here), both))
        assertEquals(setOf(oise), SearchPart.without(listOf(here), both, emptySet()))
        val index = DataPackAction.UpToDate(entry(DataPackKind.PLACES_INDEX, oise))
        assertEquals(SearchPart.PARTIAL, SearchPart.of(listOf(here, index), both))
        val coming = DataPackAction.Download(entry(DataPackKind.ADDRESSES, oise), null)
        assertEquals(SearchPart.DOWNLOADING, SearchPart.of(listOf(here, coming), both))
        // Made for a newer app: only a pack already installed serves.
        val newer = DataPackAction.NeedsAppUpdate(entry(DataPackKind.PLACES, oise, id = "oise"))
        assertEquals(SearchPart.PARTIAL, SearchPart.of(listOf(here, newer), both))
        assertEquals(SearchPart.READY, SearchPart.of(listOf(here, newer), both, setOf("oise")))
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.PARTIAL).status)
    }

    /** The phone knows a places pack by the time it was generated: the pack just installed is not « older ». */
    @Test
    fun thePackJustInstalledIsUpToDateAndARebuildIsAnUpdate() {
        val e = entry(DataPackKind.PLACES, somme)
        val same = listOf(InstalledDataPack(e.id, e.generated))
        val phone = DataPackDevice(Long.MAX_VALUE, metered = false, wifiOnly = true)
        fun plan(entry: DataPackEntry, installed: List<InstalledDataPack>) =
            DataPackPlan.plan(listOf(manifest(entry)), setOf(somme), installed, phone).single()

        assertTrue(plan(e, same) is DataPackAction.UpToDate)
        assertEquals(emptyList<DataPackEntry>(), DataPackPlan.missing(listOf(manifest(e)), setOf(somme), same))
        val rebuilt = e.copy(version = "2026-12-21.2", generated = "2026-12-21T18:00:00Z")
        assertTrue(plan(rebuilt, same) is DataPackAction.Download)
        assertEquals(listOf(rebuilt), DataPackPlan.missing(listOf(manifest(rebuilt)), setOf(somme), same))
        assertTrue(plan(e, listOf(InstalledDataPack(e.id, rebuilt.generated))) is DataPackAction.OlderThanInstalled)

        val byDay = entry(DataPackKind.ADDRESSES, somme)
        assertTrue(plan(byDay, listOf(InstalledDataPack(byDay.id, "2026-12-21"))) is DataPackAction.UpToDate)
        assertTrue(plan(byDay, listOf(InstalledDataPack(byDay.id, "2026-12-18"))) is DataPackAction.Download)
    }

    private fun manifest(vararg files: DataPackEntry) =
        DataPackManifest(country = "FR", issuedAt = "2026-12-21T09:00:00Z", files = files.toList())
}
