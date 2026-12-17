package fr.hexoria.volt.ev.feedback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripFeedbackTest {
    @Test
    fun aFeedbackSurvivesTheFileWithQuotesAndAccents() {
        val f = TripFeedback(
            timeMs = 1_786_000_000_000L,
            durationMin = 42,
            distanceKm = 61.37,
            vehicle = "Peugeot e-208 « bleue »",
            rating = TripRating.MIXED,
            topics = setOf(TripTopic.CHARGING, TripTopic.ROUTE),
            comment = "Borne \"HS\" à Albert,\nretour par l'A1",
            chargeStops = 1,
        )
        val back = TripFeedbackFile.parse(TripFeedbackFile.line(f))!!
        assertEquals(f.copy(distanceKm = 61.4), back)
        assertFalse("One feedback per line", TripFeedbackFile.line(f).contains('\n'))
    }

    @Test
    fun aBrokenLineDoesNotHideTheOthers() {
        val good = TripFeedbackFile.line(TripFeedback(1L, 10, null, null, TripRating.GOOD))
        val all = TripFeedbackFile.parseAll("$good\n{\"t\":2,\"min\"\n$good\n")
        assertEquals(2, all.size)
    }

    @Test
    fun shortTripsAreNotAsked() {
        assertFalse(TripFeedbackFile.worthAsking(4 * 60_000L))
        assertTrue(TripFeedbackFile.worthAsking(5 * 60_000L))
    }
}
