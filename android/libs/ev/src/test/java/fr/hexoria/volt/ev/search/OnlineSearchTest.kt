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
        assertEquals(49.89, (m["lat"] as Number).toDouble(), 1e-9)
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
}
