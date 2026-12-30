package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.voice.natural.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchTest {
    private val poor = LocalOutcome(results = 1, hasExactAddress = false)

    @Test
    fun nothingLeavesThePhoneUnlessSwitchedOnAndOnline() {
        assertFalse(OnlineSearchPolicy.shouldAsk("12 rue au lin amiens", poor, enabled = false, online = true))
        assertFalse(OnlineSearchPolicy.shouldAsk("12 rue au lin amiens", poor, enabled = true, online = false))
        assertTrue(OnlineSearchPolicy.shouldAsk("12 rue au lin amiens", poor, enabled = true, online = true))
    }

    @Test
    fun onlyPoorlyAnsweredFinishedTexts() {
        val good = LocalOutcome(results = 10, hasExactAddress = true)
        assertFalse(OnlineSearchPolicy.shouldAsk("12", poor, true, true))
        assertFalse(OnlineSearchPolicy.shouldAsk("?debug-info", poor, true, true))
        assertFalse(OnlineSearchPolicy.shouldAsk("12 rue au lin amiens", good, true, true))
        // An address text is asked when no exact address came, even among many streets.
        assertTrue(OnlineSearchPolicy.shouldAsk("12 rue au lin", LocalOutcome(10, false), true, true))
        assertFalse(OnlineSearchPolicy.shouldAsk("boulangerie", LocalOutcome(5, false), true, true))
        assertTrue(OnlineSearchPolicy.shouldAsk("boulangerie", LocalOutcome(0, false), true, true))
    }

    @Test
    fun onlineFirstAsksWithTheLocalSearchOnlyWhenSwitchedOnAndOnline() {
        assertTrue(OnlineSearchPolicy.shouldAskAtStart("vienne", enabled = true, online = true))
        assertFalse(OnlineSearchPolicy.shouldAskAtStart("vienne", enabled = false, online = true))
        assertFalse(OnlineSearchPolicy.shouldAskAtStart("vienne", enabled = true, online = false))
        assertFalse(OnlineSearchPolicy.shouldAskAtStart(" le ", enabled = true, online = true))
        assertFalse(OnlineSearchPolicy.shouldAskAtStart("?debug-info", enabled = true, online = true))
    }

    @Test
    fun hybridTiersNameTheWholeTextEveryWordOrLess() {
        assertEquals(0, HybridOrder.tier("vienne", "Vienne"))
        assertEquals(1, HybridOrder.tier("gare de vie", "Gare de Vienne"))
        assertEquals(1, HybridOrder.tier("rue de paris vienne", "12 Rue de Paris Vienne"))
        assertEquals(2, HybridOrder.tier("vienne", "Givors"))
        assertEquals(2, HybridOrder.tier("", "Vienne"))
    }

    @Test
    fun endpointsAreHttpsExceptTheLocalPrototype() {
        assertTrue(OnlineSearchPolicy.isAllowedEndpoint("https://volt.hexoria.fr/recherche/v1/search"))
        assertTrue(OnlineSearchPolicy.isAllowedEndpoint("http://10.0.2.2:8787/v1/search"))
        assertFalse(OnlineSearchPolicy.isAllowedEndpoint("http://volt.hexoria.fr/v1/search"))
        assertFalse(OnlineSearchPolicy.isAllowedEndpoint("ftp://x/y"))
        assertFalse(OnlineSearchPolicy.isAllowedEndpoint("not a url"))
    }

    @Test
    fun requestSendsARoundedPositionAndEscapesTheText() {
        val json = OnlineSearchJson.request(" 12 rue \"au\" lin ", 49.894067, 2.295753)
        val m = MiniJson.parse(json) as Map<*, *>
        assertEquals("12 rue \"au\" lin", m["q"])
        assertEquals(49.90, (m["lat"] as Number).toDouble(), 1e-9)
        assertEquals(2.30, (m["lon"] as Number).toDouble(), 1e-9)
        assertFalse(
            MiniJson.parse(OnlineSearchJson.request("abc", null, null)).let {
                (it as Map<*, *>).containsKey("lat")
            },
        )
    }

    @Test
    fun responseKeepsOnlyUsableEntries() {
        val json = """{"results": [
            {"name": "56 Chaussée Saint-Pierre", "address": "Amiens", "lat": 49.9, "lon": 2.3, "exact": true,
             "source": "Base Adresse Nationale", "source_date": "2026-12-18"},
            {"name": "", "lat": 1, "lon": 1}, {"name": "x", "lat": 91, "lon": 1}, {"name": "y"},
            {"name": "Rue au Lin", "lat": 49.89, "lon": 2.29, "source_date": null}]}"""
        val r = OnlineSearchJson.results(json)
        assertEquals(listOf("56 Chaussée Saint-Pierre", "Rue au Lin"), r.map { it.name })
        assertTrue(r[0].exact)
        assertEquals("2026-12-18", r[0].sourceDate)
        assertEquals(null, r[1].sourceDate)
        assertTrue(OnlineSearchJson.results("<html>").isEmpty())
    }

    @Test
    fun onlineResultsAlreadyShownLocallyAreDropped() {
        fun online(name: String, lat: Double, lon: Double) = OnlineResult(name, "", lat, lon, true, "BAN", null)
        val local = listOf(
            LocalPoint("Rue de Plachy, 12", 49.8500, 2.2000),
            LocalPoint("Boulangerie Dupont", 49.9000, 2.3000),
        )
        val kept = SearchDedup.dropKnown(
            listOf(
                online("12 Rue de Plachy", 49.85010, 2.20010), // same number, 13 m away
                online("14 Rue de Plachy", 49.85020, 2.20020), // another number
                online("Boulangerie DUPONT", 49.90050, 2.30000), // same name, 56 m
                online("Boulangerie Dupont", 49.91000, 2.30000), // same name, 1.1 km: another shop
                online("14 Rue de Plachy", 49.85021, 2.20021), // duplicate inside the online answer
            ),
            local,
        )
        assertEquals(listOf("14 Rue de Plachy", "Boulangerie Dupont"), kept.map { it.name })
        assertEquals(49.91, kept.last().lat, 1e-9)
    }

    @Test
    fun aPackPlaceAndItsMapRowUnderAnotherNameAreTheSamePlace() {
        val typed = setOf("parking", "lyon")
        val effia = LocalPoint("Parking EFFIA Lyon St Jean Cathédrale", 45.7610, 4.8270)
        assertTrue(SearchDedup.samePlaceRenamed(LocalPoint("Parking Saint-Jean", 45.7612, 4.8273), effia, typed))
        val ville = LocalPoint("Parking EFFIA Hôtel de ville", 45.7670, 4.8360)
        assertTrue(SearchDedup.samePlaceRenamed(LocalPoint("Hôtel de Ville - Indigo", 45.7672, 4.8362), ville, typed))
        // Only the words typed in common: another car park.
        assertFalse(SearchDedup.samePlaceRenamed(LocalPoint("Parking Lyon Jacobins", 45.7660, 4.8380), ville, typed))
        assertFalse(SearchDedup.samePlaceRenamed(LocalPoint("Parking Saint-Jean", 45.7670, 4.8273), effia, typed))
        assertFalse(
            SearchDedup.samePlaceRenamed(
                LocalPoint("Parking Gare", 45.7600, 4.8271),
                LocalPoint("Parking Halles", 45.7601, 4.8272),
            ),
        )
    }

    @Test
    fun theOnlineAnswerHasTwoSecondsFromTheStartOfTheSearch() {
        assertEquals(2_000L, OnlineSearchPolicy.TOTAL_BUDGET_MS)
        assertEquals(2_000L, OnlineSearchPolicy.remainingMs(10_000, 10_000))
        assertEquals(500L, OnlineSearchPolicy.remainingMs(10_000, 11_500))
        assertFalse(OnlineSearchPolicy.remainingMs(10_000, 12_000) > 0)
        assertFalse(OnlineSearchPolicy.remainingMs(10_000, 14_000) > 0)
    }

    @Test
    fun aCommuneIsATownAnAddressOrAPlaceInItIsNot() {
        fun town(name: String, address: String, exact: Boolean = false) =
            OnlineResult(name, address, 50.1, 1.8, exact, "IGN", null).isTown
        assertTrue(town("Abbeville", "80100"))
        assertTrue(town("Abbeville", "80100 Abbeville"))
        assertFalse(town("Gare", "80100 Abbeville"))
        assertFalse(town("Rue de Paris", "80100 Abbeville"))
        assertFalse(town("Abbeville", ""))
        assertFalse(town("12 Rue de Paris", "80100", exact = true))
    }
}
