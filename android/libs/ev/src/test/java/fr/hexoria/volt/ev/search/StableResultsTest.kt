package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The single search list: late online results, changed queries, duplicates, a touch during enrichment. */
class StableResultsTest {
    private fun row(name: String, lat: Double = 50.1, lon: Double = 1.83, source: ResultSource = ResultSource.LOCAL) =
        ResultRow("$name@$lat,$lon", name, lat, lon, source, name)

    private fun names(s: StableResults<String>) = s.shown.map { it.name }

    private val abbeville = row("Abbeville")
    private val gare = row("Gare d'Abbeville", 50.102, 1.826)
    private val leclerc = row("E.Leclerc Abbeville", 50.115, 1.85)
    private val mairie = row("Mairie d'Abbeville", 50.105, 1.834)

    @Test
    fun lateOnlineResultsOnlyFillTheListBelowTheLocalOnes() {
        val s = StableResults<String>()
        s.start(1)
        assertTrue(s.onLocal(1, listOf(abbeville, gare), 0, last = true))
        val online = row("Musée Boucher-de-Perthes", 50.106, 1.832, ResultSource.ONLINE)
        // 1.5 s later the network answers: appended, the local rows have not moved.
        assertTrue(s.onOnline(1, listOf(online)))
        assertEquals(listOf("Abbeville", "Gare d'Abbeville", "Musée Boucher-de-Perthes"), names(s))
    }

    @Test
    fun anOnlineRowNamedAsTypedGoesBeforeLocalRowsNamedLessWellAtTheLastLocalBatch() {
        val s = StableResults<String>()
        s.start(1, "vienne")
        val bus = row("Vienne Bus", 45.52, 4.87)
        val hotel = row("Hôtel du Rhône", 45.52, 4.87)
        s.onLocal(1, listOf(hotel), 0, last = false)
        s.tick()
        val town = row("Vienne", 45.525, 4.874, ResultSource.ONLINE)
        val other = row("Rue de Paris", 45.52, 4.86, ResultSource.ONLINE)
        // Before the engine's last batch the online rows only come below: the shown row does not move.
        assertTrue(s.onOnline(1, listOf(other, town)))
        assertEquals("Hôtel du Rhône", names(s).first())
        // The last batch reorders once: relevance before provenance, local rows in their order among themselves.
        assertTrue(s.onLocal(1, listOf(hotel, bus), 300, last = true))
        assertEquals(listOf("Vienne", "Hôtel du Rhône", "Vienne Bus", "Rue de Paris"), names(s))
    }

    @Test
    fun onlineRowsArrivingAfterTheLastLocalBatchNeverMoveTheShownRows() {
        val s = StableResults<String>()
        s.start(1, "vienne")
        val bus = row("Vienne Bus", 45.52, 4.87)
        val hotel = row("Hôtel du Rhône", 45.52, 4.87)
        s.onLocal(1, listOf(hotel, bus), 0, last = true)
        val shown = names(s)
        // Even named exactly as typed, a late online row goes below what the user may already be reading.
        assertTrue(s.onOnline(1, listOf(row("Vienne", 45.525, 4.874, ResultSource.ONLINE))))
        assertEquals(shown, names(s).take(shown.size))
        assertEquals("Vienne", names(s).last())
    }

    @Test
    fun aTouchedListKeepsItsRowsWhenAnOnlineRowNamedAsTypedComes() {
        val s = StableResults<String>()
        s.start(1, "vienne")
        s.onLocal(1, listOf(row("Hôtel du Rhône", 45.52, 4.87)), 0, last = true)
        s.hold(true)
        s.hold(false)
        s.onOnline(1, listOf(row("Vienne", 45.525, 4.874, ResultSource.ONLINE)))
        assertEquals("Hôtel du Rhône", names(s).first())
    }

    @Test
    fun aTownRowTouchedIsNotReplacedByTheStationNamedAfterIt() {
        val s = StableResults<String>()
        s.start(1, "vienne")
        val commune = ResultRow("pack:vienne", "Vienne", 45.525, 4.874, ResultSource.LOCAL, "commune")
        s.onLocal(1, listOf(commune), 0, last = false)
        s.hold(true)
        s.hold(false)
        // The map's rows come: the station named as the town 500 m away, the town's own row 2 km away.
        val station = ResultRow("map:gare", "Vienne", 45.5205, 4.8735, ResultSource.LOCAL, "gare")
        val town = ResultRow("map:ville", "Vienne", 45.505, 4.870, ResultSource.LOCAL, "ville")
        s.onLocal(1, listOf(station, town), 50, last = true)
        assertEquals("commune", s.shown.first().payload)
    }

    @Test
    fun aTownRowTakesItsOnlyNamesakeNearby() {
        val s = StableResults<String>()
        s.start(1, "vienne")
        s.onLocal(1, listOf(ResultRow("pack:vienne", "Vienne", 45.525, 4.874, ResultSource.LOCAL, "commune")), 0, false)
        s.hold(true)
        s.hold(false)
        s.onLocal(1, listOf(ResultRow("map:ville", "Vienne", 45.522, 4.870, ResultSource.LOCAL, "ville")), 50, true)
        assertEquals(listOf("ville"), s.shown.map { it.payload })
    }

    @Test
    fun answersOfAReplacedQueryAreIgnored() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(abbeville), 0, last = false)
        s.start(2)
        // The old local batch and the old online answer arrive while the new search runs: nothing changes.
        assertFalse(s.onLocal(1, listOf(gare), 50, last = true))
        assertFalse(s.onOnline(1, listOf(row("Ancien résultat", source = ResultSource.ONLINE))))
        assertTrue(s.shown.isEmpty())
        assertTrue(s.onLocal(2, listOf(leclerc), 200, last = true))
        assertEquals(listOf("E.Leclerc Abbeville"), names(s))
    }

    @Test
    fun duplicatesAcrossSourcesAndBatchesAreShownOnce() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(abbeville, gare, gare), 0, last = true)
        val sameGare = row("Gare d'Abbeville", 50.1024, 1.8262, ResultSource.ONLINE) // 50 m away
        val sameKey = abbeville.copy(source = ResultSource.ONLINE)
        val number12 = row("12 Rue Duchesne de la Motte", 50.108396, 1.832247, ResultSource.ONLINE)
        val number14 = row("14 Rue Duchesne de la Motte", 50.10845, 1.8323, ResultSource.ONLINE)
        s.onOnline(1, listOf(sameGare, sameKey, number12, number14))
        assertEquals(
            listOf("Abbeville", "Gare d'Abbeville", "12 Rue Duchesne de la Motte", "14 Rue Duchesne de la Motte"),
            names(s),
        )
    }

    @Test
    fun theRowUnderTheFingerStaysUntilRelease() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(abbeville, gare, leclerc), 0, last = false)
        assertTrue(s.tick())
        s.hold(true)
        val touched = s.rowAt(1)
        // The engine refines and the network answers while the finger is down: the list does not move.
        assertFalse(s.onLocal(1, listOf(mairie, abbeville, leclerc, gare), 450, last = true))
        assertFalse(s.onOnline(1, listOf(row("Office de tourisme", 50.104, 1.833, ResultSource.ONLINE))))
        assertEquals(touched, s.rowAt(1))
        assertEquals("Gare d'Abbeville", s.rowAt(1)!!.name)
        // On release the latest state comes in: a list touched keeps its rows in place, the new ones below.
        assertTrue(s.hold(false))
        assertEquals(
            listOf("Abbeville", "Gare d'Abbeville", "E.Leclerc Abbeville", "Mairie d'Abbeville", "Office de tourisme"),
            names(s),
        )
    }

    @Test
    fun theFirstBatchWaitsBrieflyAndTheLastOneGivesTheEngineOrder() {
        val s = StableResults<String>()
        s.start(1)
        // The offline packs answer first; the map results follow 60 ms later: one display, no reordering seen.
        assertFalse(s.onLocal(1, listOf(leclerc), 0, last = false))
        assertFalse(s.onLocal(1, listOf(abbeville, leclerc), 60, last = false))
        assertTrue(s.tick())
        assertEquals(listOf("Abbeville", "E.Leclerc Abbeville"), names(s))
        // Without a second batch, the hold ends by the timer.
        val t = StableResults<String>()
        t.start(1)
        t.onLocal(1, listOf(gare), 0, last = false)
        assertTrue(t.tick())
        assertEquals(listOf("Gare d'Abbeville"), names(t))
        // The engine's last batch decides the order, even after the first rows were shown a while.
        assertTrue(s.onLocal(1, listOf(mairie, abbeville, leclerc), 600, last = true))
        assertEquals(listOf("Mairie d'Abbeville", "Abbeville", "E.Leclerc Abbeville"), names(s))
    }

    @Test
    fun offlineTheLocalListIsFinalAndNarrowingKeepsFittingRows() {
        val s = StableResults<String>()
        s.start(1)
        assertTrue(s.onLocal(1, listOf(abbeville, gare, leclerc), 0, last = true))
        // No network: no online batch ever comes, the list is complete as it is.
        assertFalse(s.tick())
        // The user types on ("abbeville g"): rows that still fit stay while the new search runs.
        s.start(2) { it.name.startsWith("Gare") || it.name == "Abbeville" }
        assertEquals(listOf("Abbeville", "Gare d'Abbeville"), names(s))
    }

    @Test
    fun anEmptyOrPartialBatchBeforeTheEndNeverBlanksTheList() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(abbeville), 0, last = true)
        // One more letter: the row still fits and stays; the packs answer first with nothing.
        s.start(2) { true }
        assertFalse(s.onLocal(2, emptyList(), 1_500, last = false))
        assertEquals(listOf("Abbeville"), names(s))
        // A partial batch without it: the row of the shorter text stays, below what this search found.
        s.onLocal(2, listOf(gare), 1_550, last = false)
        assertEquals(listOf("Gare d'Abbeville", "Abbeville"), names(s))
        // The last batch decides: a row it no longer has goes then.
        s.onLocal(2, listOf(gare, leclerc), 1_700, last = true)
        assertEquals(listOf("Gare d'Abbeville", "E.Leclerc Abbeville"), names(s))
    }

    @Test
    fun aSearchThatFindsNothingEmptiesTheListAtItsEnd() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(abbeville), 0, last = true)
        s.start(2) { true }
        s.onLocal(2, emptyList(), 100, last = false)
        assertEquals(listOf("Abbeville"), names(s))
        assertTrue(s.onLocal(2, emptyList(), 400, last = true))
        assertTrue(s.shown.isEmpty())
    }

    @Test
    fun rowsShownBeforeTheEndDoNotMoveBetweenBatches() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, listOf(gare, abbeville), 0, last = false)
        s.tick()
        assertEquals(listOf("Gare d'Abbeville", "Abbeville"), names(s))
        // The engine reorders and adds a row: the shown rows keep their order, the new one comes below.
        s.onLocal(1, listOf(abbeville, leclerc, gare), 150, last = false)
        assertEquals(listOf("Gare d'Abbeville", "Abbeville", "E.Leclerc Abbeville"), names(s))
        s.onLocal(1, listOf(mairie, abbeville, leclerc, gare), 200, last = false)
        assertEquals(listOf("Gare d'Abbeville", "Abbeville", "E.Leclerc Abbeville", "Mairie d'Abbeville"), names(s))
    }

    @Test
    fun theTownComesFirstWhenTheMapsAnswerAfterThePacks() {
        // « abbeville » on the phone (23/12): the packs answer first with shops named after the town, the maps 1.5 s
        // later with the town itself, ranked first by the engine. It must end first, not 4th.
        val s = StableResults<String>()
        s.start(1)
        val autoClean = row("Auto Clean Abbeville", 50.13, 1.88)
        val karting = row("Abbeville Somme Karting", 50.14, 1.82)
        val aerodrome = row("Aérodrome d'Abbeville", 50.143, 1.831)
        s.onLocal(1, listOf(autoClean, karting, aerodrome), 0, last = false)
        s.tick()
        assertEquals(listOf("Auto Clean Abbeville", "Abbeville Somme Karting", "Aérodrome d'Abbeville"), names(s))
        // Before the end, the maps' town comes below what is shown: nothing moves yet.
        s.onLocal(1, listOf(abbeville, autoClean, karting, aerodrome), 1_400, last = false)
        assertEquals("Auto Clean Abbeville", names(s).first())
        s.onLocal(1, listOf(abbeville, gare, autoClean, karting, aerodrome), 1_500, last = true)
        assertEquals(listOf("Abbeville", "Gare d'Abbeville"), names(s).take(2))
    }

    @Test
    fun aListAlreadyTouchedKeepsItsOrderAtTheLastBatch() {
        // The same « abbeville », but the user touched (or scrolled) the list before the maps answered: the rows read
        // stay where they are, the town comes below them, nothing moves under the eyes of someone about to tap.
        val s = StableResults<String>()
        s.start(1)
        val autoClean = row("Auto Clean Abbeville", 50.13, 1.88)
        val karting = row("Abbeville Somme Karting", 50.14, 1.82)
        s.onLocal(1, listOf(autoClean, karting), 0, last = false)
        s.tick()
        s.hold(true)
        s.hold(false)
        s.onLocal(1, listOf(abbeville, gare, autoClean, karting), 1_500, last = true)
        assertEquals(
            listOf("Auto Clean Abbeville", "Abbeville Somme Karting", "Abbeville", "Gare d'Abbeville"),
            names(s),
        )
        // The next search starts untouched: its last batch gives the engine's order again.
        s.start(2)
        s.onLocal(2, listOf(autoClean, karting), 0, last = false)
        s.tick()
        s.onLocal(2, listOf(abbeville, autoClean, karting), 1_500, last = true)
        assertEquals("Abbeville", names(s).first())
    }

    // « parking lyon » with the list touched: the packs' rows first, then the map's rows of the same car parks under
    // other names and keys (the emulator showed it, 25/12).
    private val halles = row("Les Halles - Indigo", 45.7630, 4.8350)
    private val effiaJean = row("Parking EFFIA Lyon St Jean Cathedrale", 45.7610, 4.8270)
    private val effiaVille = row("Parking EFFIA Hôtel de ville", 45.7670, 4.8360)
    private val bellecour = row("Place Bellecour", 45.7578, 4.8320)
    private val perrache = row("Quai Perrache", 45.7490, 4.8260)
    private val saintJean = row("Parking Saint-Jean", 45.7612, 4.8273)
    private val indigoVille = row("Hôtel de Ville - Indigo", 45.7672, 4.8362)
    private val jacobins = row("Parking Lyon Jacobins", 45.7660, 4.8380)

    private fun touchedAfterTheFirstBatch(s: StableResults<String>) {
        s.start(1, query = "parking lyon")
        s.onLocal(1, listOf(halles, effiaJean, effiaVille, bellecour, perrache), 0, last = false)
        s.tick()
        s.hold(true)
        s.hold(false)
    }

    @Test
    fun aTouchedListShowsTheMapRowInThePlaceOfItsPackRow() {
        // Each map row takes its pack row's place, the same car park is never shown twice, and « Parking Lyon
        // Jacobins » 170 m away, which shares only the words typed, is a new row below.
        val s = StableResults<String>()
        touchedAfterTheFirstBatch(s)
        s.onLocal(1, listOf(halles, saintJean, indigoVille, jacobins, bellecour, perrache), 1_000, last = false)
        val expected = listOf(
            "Les Halles - Indigo",
            "Parking Saint-Jean",
            "Hôtel de Ville - Indigo",
            "Place Bellecour",
            "Quai Perrache",
            "Parking Lyon Jacobins",
        )
        assertEquals(expected, names(s))
        s.onLocal(1, listOf(halles, jacobins, saintJean, indigoVille, perrache, bellecour), 2_000, last = true)
        assertEquals(expected, names(s))
    }

    @Test
    fun onlyTheRowsSeenStayInPlaceBelowTheEngineOrderComesBack() {
        // Emulator, 25/12: the list touched with 6 rows on screen, a car park 500 m away came in the 2nd batch and was
        // put 25th, under rows 1.4 km away nobody had seen. Rows seen and one more keep their place; below, the
        // engine's order.
        val s = StableResults<String>()
        s.start(1, query = "parking lyon")
        val rows = (1..8).map { row("Parking $it", 45.76 + it * 0.001, 4.83) }
        s.onLocal(1, rows, 0, last = false)
        s.tick()
        s.seen(3)
        s.hold(true)
        s.hold(false)
        s.onLocal(1, rows.take(5) + jacobins + rows.drop(5), 1_000, last = false)
        val expected = rows.take(5).map { it.name } + "Parking Lyon Jacobins" + rows.drop(5).map { it.name }
        assertEquals(expected, names(s))
        // A row past the seen part the engine drops at its last batch goes, as it was never seen.
        s.onLocal(1, rows.take(5) + jacobins + rows.drop(6), 2_000, last = true)
        assertEquals(expected - "Parking 6", names(s))
    }

    @Test
    fun aTouchedListKeepsARowDroppedWithoutReplacementInPlace() {
        // Before the last batch too: nothing below it comes up.
        val s = StableResults<String>()
        touchedAfterTheFirstBatch(s)
        s.onLocal(1, listOf(halles, effiaJean, bellecour, perrache, jacobins), 1_000, last = false)
        assertEquals(
            listOf(
                "Les Halles - Indigo",
                "Parking EFFIA Lyon St Jean Cathedrale",
                "Parking EFFIA Hôtel de ville",
                "Place Bellecour",
                "Quai Perrache",
                "Parking Lyon Jacobins",
            ),
            names(s),
        )
    }

    @Test
    fun aShownCommuneStaysInPlaceWhenTheMapsGiveTheSameTownBeforeTheEnd() {
        val s = StableResults<String>()
        s.start(1)
        val commune = ResultRow("places|Abbeville", "Abbeville", 50.1054, 1.8332, ResultSource.LOCAL, "Commune (80)")
        s.onLocal(1, listOf(commune, gare), 0, last = false)
        s.tick()
        // The maps merge the Places commune into their town, 300 m away: the row is updated in place.
        val town = ResultRow("map|Abbeville", "Abbeville", 50.1080, 1.8330, ResultSource.LOCAL, "Town")
        s.onLocal(1, listOf(leclerc, town, gare), 1_800, last = false)
        assertEquals(listOf("Abbeville", "Gare d'Abbeville", "E.Leclerc Abbeville"), names(s))
        assertEquals("Town", s.rowAt(0)?.payload)
    }

    @Test
    fun aRowOfTheShorterTextLeavesTheHeadAtTheFirstRealBatch() {
        val s = StableResults<String>()
        s.start(1)
        val peche = row("AB Pêche", 50.2, 1.9)
        s.onLocal(1, listOf(peche, abbeville), 0, last = true)
        s.start(2) { true }
        // An empty batch changes nothing; the first one with rows puts what it found first.
        assertFalse(s.onLocal(2, emptyList(), 400, last = false))
        s.onLocal(2, listOf(abbeville, gare), 500, last = false)
        assertEquals(listOf("Abbeville", "Gare d'Abbeville", "AB Pêche"), names(s))
        s.onLocal(2, listOf(abbeville, gare), 1_700, last = true)
        assertEquals(listOf("Abbeville", "Gare d'Abbeville"), names(s))
    }
}
