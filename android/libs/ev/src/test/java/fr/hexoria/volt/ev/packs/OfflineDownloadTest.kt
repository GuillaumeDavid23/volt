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

    /** The two regions of [job]: [ready] of them have their map, the others are in [map]. */
    @Suppress("LongParameterList")
    private fun view(
        remaining: Long,
        ready: Int,
        search: SearchPart,
        map: MapPart = MapPart.MISSING,
        paused: Set<String> = emptySet(),
        bytes: SearchBytes = SearchBytes(),
    ): OfflineView {
        val regions = job.maps.keys.mapIndexed { i, id ->
            OfflineRegion(id, if (i < ready) MapPart.INSTALLED else map, search, id in paused)
        }
        return OfflineView.of(job.copy(paused = paused), regions, remaining, bytes)
    }

    @Test
    fun aJobSurvivesTheEndOfTheAppAndAForeignTextIsIgnored() {
        for (paused in listOf(emptySet(), setOf(oise), setOf(somme, oise))) {
            assertEquals(job.copy(paused = paused), OfflineJob.decode(job.copy(paused = paused).encode()))
        }
        val spaced = OfflineJob(mapOf("US_New York_East" to 5L), setOf("US_New York_East"))
        assertEquals(spaced, OfflineJob.decode(spaced.encode()))
        val foreign =
            listOf(null, "", "offline-3\n5 active x", "offline-2\n5 maybe x", "offline-2\n5 x", "offline-2\nx active 5")
        for (text in foreign) assertNull(text, OfflineJob.decode(text))
        assertNull(OfflineJob.decode(OfflineJob().encode()))
    }

    /** An update of the app must neither lose the download nor wake what was paused. */
    @Test
    fun aJobOfTheVersionsBeforeIsStillRead() {
        assertEquals(job, OfflineJob.decode("offline-1\nfalse\n60 $somme\n30 $oise"))
        val paused = OfflineJob.decode("offline-1\ntrue\n60 $somme\n30 $oise")
        assertEquals(job.copy(paused = setOf(somme, oise)), paused)
        for (text in listOf("offline-1", "offline-1\nmaybe\n5 x", "offline-1\nfalse\nx 5")) {
            assertNull(text, OfflineJob.decode(text))
        }
    }

    @Test
    fun aNewRegionWakesOnlyItself() {
        val held = job.copy(paused = setOf(somme, oise))
        val more = held.change(mapOf("France_Nord" to 5L))
        assertEquals(setOf("France_Nord"), more.active)
        assertEquals(held.paused, more.paused)
        // Asked for again, a paused region goes on, and keeps the size it joined with.
        val again = more.change(mapOf(somme to 10L))
        assertEquals(setOf("France_Nord", somme), again.active)
        assertEquals(60L, again.maps[somme])
        assertEquals(OfflineJob(mapOf(oise to 30L), setOf(oise)), held.change(emptyMap(), setOf(somme)))
    }

    @Test
    fun oneProgressCountsMapsAndSearchTogether() {
        val v = view(45, 1, SearchPart.DOWNLOADING, map = MapPart.ACTIVE, bytes = SearchBytes(5, 10))
        assertEquals(OfflineStatus.RUNNING, v.status)
        assertEquals(50, v.doneBytes)
        assertEquals(100, v.totalBytes)
        assertEquals(50, v.percent)
    }

    @Test
    fun hundredPercentMeansThereIsNothingLeftToReceive() {
        assertEquals(99, view(0, 1, SearchPart.READY, map = MapPart.ACTIVE, bytes = SearchBytes(10, 10)).percent)
        val done = view(0, 2, SearchPart.READY, bytes = SearchBytes(10, 10))
        assertEquals(OfflineStatus.READY to 100, done.status to done.percent)
    }

    @Test
    fun theSearchNeverHoldsTheMaps() {
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.DENIED).status)
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.NONE).status)
        for (s in listOf(SearchPart.CHECKING, SearchPart.UNREACHABLE, SearchPart.WAITING_WIFI, SearchPart.NO_SPACE)) {
            assertEquals(OfflineStatus.MAPS_READY, view(0, 2, s).status)
            assertEquals(OfflineStatus.RUNNING, view(50, 0, s, map = MapPart.ACTIVE).status)
        }
        assertEquals(OfflineStatus.RUNNING, view(0, 2, SearchPart.DOWNLOADING).status)
    }

    @Test
    fun aCutAPauseAndARefusalAreToldApart() {
        val both = setOf(somme, oise)
        assertEquals(OfflineStatus.INTERRUPTED, view(50, 0, SearchPart.READY).status)
        assertEquals(OfflineStatus.PAUSED, view(50, 0, SearchPart.UNREACHABLE, paused = both).status)
        assertEquals(OfflineStatus.REFUSED, view(50, 0, SearchPart.DENIED, MapPart.REFUSED).status)
        assertEquals(OfflineStatus.READY, view(0, 2, SearchPart.READY, paused = both).status)
    }

    /** What is paused neither stops the others, nor is forgotten once they are done. */
    @Test
    fun aPausedRegionIsToldApartFromTheOthers() {
        fun with(map: MapPart, search: SearchPart) = OfflineView.of(
            job.copy(paused = setOf(oise)),
            listOf(OfflineRegion(somme, map, search), OfflineRegion(oise, MapPart.MISSING, SearchPart.CHECKING, true)),
            30,
            SearchBytes(),
        )
        val running = with(MapPart.ACTIVE, SearchPart.READY)
        assertEquals(OfflineStatus.RUNNING to SearchPart.READY, running.status to running.search)
        assertEquals(setOf(oise), running.paused)
        val left = with(MapPart.INSTALLED, SearchPart.READY)
        assertEquals(OfflineStatus.PAUSED, left.status)
        assertFalse(left.needsServer)
        assertTrue(left.percent < 100)
        // The search of the first is missing, the map of the other too: neither « ready » nor given up.
        val missing = with(MapPart.INSTALLED, SearchPart.UNREACHABLE)
        assertEquals(OfflineStatus.PAUSED, missing.status)
        assertTrue(missing.needsServer)
        assertTrue(with(MapPart.INSTALLED, SearchPart.WAITING_WIFI).needsWifi)
        assertFalse(with(MapPart.NO_SPACE, SearchPart.READY).needsServer)
        assertTrue(with(MapPart.NO_SPACE, SearchPart.READY).needsSpace)
        assertTrue(with(MapPart.INSTALLED, SearchPart.NO_SPACE).needsSpace)
        assertFalse(with(MapPart.ACTIVE, SearchPart.NO_SPACE).needsSpace)
        assertFalse(with(MapPart.MISSING, SearchPart.READY).needsSpace)
        assertFalse(with(MapPart.REFUSED, SearchPart.DENIED).needsServer)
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
        assertEquals(SearchPart.NONE, SearchPart.ofRegion(listOf(DataPackAction.UpToDate(index)), somme))
        val both = listOf(DataPackAction.UpToDate(index), DataPackAction.Download(places, null))
        assertEquals(SearchPart.DOWNLOADING, SearchPart.ofRegion(both, somme, running = true))
        assertEquals(SearchPart.AVAILABLE, SearchPart.ofRegion(both, somme))
        assertEquals(SearchPart.NONE, SearchPart.ofRegion(both, oise))
        assertFalse(DataPackPlan.hasSearch(listOf(manifest(index)), setOf(somme)))
        assertTrue(DataPackPlan.hasSearch(listOf(manifest(index, places)), setOf(somme)))
    }

    /** Addresses without the places are not « available »: each file counts. */
    @Test
    fun aRegionIsReadyOnlyWithEachOfItsFiles() {
        val addresses = DataPackAction.UpToDate(entry(DataPackKind.ADDRESSES, somme))
        val places = entry(DataPackKind.PLACES, somme)
        fun of(other: DataPackAction, installed: Set<String> = emptySet()) =
            SearchPart.ofRegion(listOf(addresses, other), somme, installed)
        assertEquals(SearchPart.READY, of(DataPackAction.UpToDate(places)))
        assertEquals(SearchPart.AVAILABLE, of(DataPackAction.Download(places, null)))
        assertEquals(SearchPart.WAITING_WIFI, of(DataPackAction.WaitingForWifi(places)))
        assertEquals(SearchPart.NO_SPACE, of(DataPackAction.NotEnoughSpace(places, 5)))
        assertEquals(SearchPart.NEEDS_UPDATE, of(DataPackAction.NeedsAppUpdate(places)))
        // An older pack on the phone still serves, whatever holds its update up.
        for (held in listOf(DataPackAction.WaitingForWifi(places), DataPackAction.NeedsAppUpdate(places))) {
            assertEquals(SearchPart.READY, of(held, setOf(places.id)))
        }
        // No pack of chargers exists: it must not hold a region for ever.
        val chargers = DataPackAction.NeedsAppUpdate(places.copy(kind = DataPackKind.CHARGERS))
        assertEquals(SearchPart.READY, SearchPart.ofRegion(listOf(addresses, chargers), somme))
    }

    @Test
    fun severalRegionsAreReadyOnlyWhenEachIs() {
        fun together(vararg p: SearchPart) = SearchPart.together(p.toList())
        assertEquals(SearchPart.READY, together(SearchPart.READY, SearchPart.READY))
        assertEquals(SearchPart.PARTIAL, together(SearchPart.READY, SearchPart.NONE))
        assertEquals(SearchPart.DENIED, together(SearchPart.READY, SearchPart.DENIED, SearchPart.NONE))
        assertEquals(SearchPart.DOWNLOADING, together(SearchPart.WAITING_WIFI, SearchPart.DOWNLOADING))
        assertEquals(SearchPart.UNREACHABLE, together(SearchPart.READY, SearchPart.UNREACHABLE))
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
