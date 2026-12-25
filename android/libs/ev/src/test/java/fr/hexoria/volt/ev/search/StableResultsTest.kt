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

    @Test
    fun aTouchedListShowsTheMapRowInThePlaceOfItsPackRow() {
        // « parking amiens » (emulator, 25/12): the packs' « EFFIA … St Leu » is shown, the list touched, then the last
        // batch gives the map's « Parking Saint-Leu » instead, under another key. It takes the pack row's place, the
        // same parking is not shown twice, and nothing shown moves (« Place Louis Sellier » came up above it).
        val s = StableResults<String>()
        s.start(1)
        val indigo = row("Les Halles - Indigo", 49.8955, 2.2958)
        val effia = row("Parking EFFIA Amiens St Leu Cathedrale", 49.8970, 2.3000)
        val sellier = row("Place Louis Sellier", 49.8920, 2.2990)
        val saintLeu = row("Parking Saint-Leu", 49.8972, 2.3004)
        s.onLocal(1, listOf(indigo, effia, sellier), 0, last = false)
        s.tick()
        s.hold(true)
        s.hold(false)
        s.onLocal(1, listOf(indigo, saintLeu, sellier), 2_000, last = true)
        assertEquals(
            listOf("Les Halles - Indigo", "Parking Saint-Leu", "Place Louis Sellier"),
            names(s),
        )
    }

    @Test
    fun aTouchedListKeepsARowDroppedWithoutReplacementInPlace() {
        // Another car park nearby shares only « Parking »: it is not the same place and comes below.
        val s = StableResults<String>()
        s.start(1)
        val indigo = row("Les Halles - Indigo", 49.8955, 2.2958)
        val gare = row("Parking Gare du Nord", 49.8970, 2.3000)
        val sellier = row("Place Louis Sellier", 49.8920, 2.2990)
        val halles = row("Parking Halles du Beffroi", 49.8972, 2.3004)
        s.onLocal(1, listOf(indigo, gare, sellier), 0, last = false)
        s.tick()
        s.hold(true)
        s.hold(false)
        s.onLocal(1, listOf(indigo, sellier, halles), 2_000, last = true)
        assertEquals(
            listOf("Les Halles - Indigo", "Parking Gare du Nord", "Place Louis Sellier", "Parking Halles du Beffroi"),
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
