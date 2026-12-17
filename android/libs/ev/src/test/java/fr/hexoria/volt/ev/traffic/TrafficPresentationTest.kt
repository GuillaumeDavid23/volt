package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficPresentationTest {
    private val t0 = 1_765_000_000_000L
    private val open = TrafficSource("dir", "Bison Futé / DIR, transport.data.gouv.fr", "Licence Ouverte 2.0")
    private val actionC = TrafficSource("bf-c", "Bison Futé", "Licence Action C", LicenceTerms.BISON_FUTE_ACTION_C)

    private fun event(
        id: String,
        source: TrafficSource = actionC,
        producer: String? = "DIR Nord",
        safety: SafetyCategory? = null,
        endMs: Long? = null,
    ) = TrafficEvent(
        id,
        TrafficEventType.OBSTRUCTION,
        EventCertainty.CERTAIN,
        TrafficLocation(listOf(GeoPoint(50.0, 2.0)), "N25", EventDirection.BOTH),
        t0,
        endMs,
        t0,
        null,
        source,
        producer = producer,
        safety = safety,
    )

    @Test
    fun licensedDataCreditsTheProducerOpenDataTheSource() {
        assertEquals("Information fournie par DIR Nord", TrafficPresentation.attribution(event("a")))
        assertEquals("Bison Futé", TrafficPresentation.attribution(event("b", producer = null)))
        assertEquals(open.attribution, TrafficPresentation.attribution(event("c", source = open)))
    }

    @Test
    fun updateTimeFallsBackToTheFeed() {
        val feed = FeedTimes(publishedAtMs = t0 - 5, changedAtMs = t0, checkedAtMs = t0)
        assertEquals(t0, TrafficPresentation.updatedAtMs(event("a"), feed))
        assertEquals(t0 - 5, TrafficPresentation.updatedAtMs(event("a").copy(versionMs = null), feed))
        assertNull(TrafficPresentation.updatedAtMs(event("a").copy(versionMs = null), null))
    }

    @Test
    fun safetyEventsComeFirstThenRouteOrder() {
        val items = listOf(
            event("works") to 1_000.0,
            event("ice", safety = SafetyCategory.SLIPPERY_ROAD) to 9_000.0,
            event("lanes") to 500.0,
            event("wrongWay", safety = SafetyCategory.WRONG_WAY_DRIVER) to 20_000.0,
        )
        val ordered = TrafficPresentation.order(items, { it.first }, { it.second }).map { it.first.id }
        assertEquals(listOf("ice", "wrongWay", "lanes", "works"), ordered)
    }

    @Test
    fun endedOrWithdrawnEventsAreNotKept() {
        assertTrue(TrafficPresentation.mayKeep(event("a"), t0, setOf("a")))
        assertTrue(TrafficPresentation.mayKeep(event("a"), t0, null))
        assertFalse(TrafficPresentation.mayKeep(event("a", endMs = t0), t0, null))
        assertFalse(TrafficPresentation.mayKeep(event("a"), t0, setOf("b")))
    }

    @Test
    fun producerNamesAreShortAndFaithful() {
        assertEquals("DIR Nord", Datex2Parser.producerName("Direction interdépartementale des routes/DIR Nord"))
        assertEquals("APRR", Datex2Parser.producerName("Société concessionnaire d'autoroute/APRR"))
        assertEquals("Gendarmerie – CORG", Datex2Parser.producerName("Gendarmerie/CORG"))
        assertEquals(
            "Direction interdépartementale des routes",
            Datex2Parser.producerName("Direction interdépartementale des routes"),
        )
    }
}
