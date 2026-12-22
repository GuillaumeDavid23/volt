package fr.hexoria.volt.app

import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.app.traffic.VoltRoadEventText
import fr.hexoria.volt.ev.traffic.GeoPoint
import fr.hexoria.volt.ev.traffic.RoadEvent
import fr.hexoria.volt.ev.traffic.RoadEventAhead
import fr.hexoria.volt.ev.traffic.RoadEventShown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An event always says how sure it is and who reported it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltRoadEventTextTest {
    private val text = VoltRoadEventText(ApplicationProvider.getApplicationContext())

    private fun ahead(shown: RoadEventShown, closed: Boolean = false, road: String = "A0016") = RoadEventAhead(
        RoadEvent(
            "a", 1, "C", "DIR Nord", "accident", "", closed, RoadEvent.Certainty.CERTAIN, RoadEvent.Status.ACTIVE,
            1_800_000_000, null, "", road, "", null, listOf(GeoPoint(50.0, 2.0)), null, "",
        ),
        shown,
        12_300.0,
    )

    @Test
    fun whatWhereAndHowSure() {
        assertEquals("Accident signalé · A16", text.title(ahead(RoadEventShown.CONFIRMED)))
        assertEquals("Fermeture signalée", text.title(ahead(RoadEventShown.CONFIRMED, closed = true, road = "")))
        assertEquals(
            "dans 12 km · Confirmé · Sens de circulation non vérifié",
            text.state(ahead(RoadEventShown.CONFIRMED)),
        )
        val sure = ahead(RoadEventShown.CONFIRMED)
        assertEquals("dans 12 km · Confirmé", text.state(sure.copy(sameWay = true)))
        assertEquals("dans 12 km · Confirmé · Sens opposé", text.state(sure.copy(sameWay = false)))
        assertTrue(text.state(ahead(RoadEventShown.UNCONFIRMED)).contains("Non confirmé"))
        assertTrue(text.state(ahead(RoadEventShown.STALE)).contains("Information ancienne"))
        assertTrue(text.state(ahead(RoadEventShown.PLANNED)).contains("Prévu à partir du 15/01/2027"))
    }

    @Test
    fun whoReportedIt() = assertEquals(
        "Information fournie par DIR Nord · heure inconnue",
        text.attribution(ahead(RoadEventShown.CONFIRMED)),
    )
}
