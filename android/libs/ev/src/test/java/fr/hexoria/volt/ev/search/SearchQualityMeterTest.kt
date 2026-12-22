package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQualityMeterTest {
    private var now = 1_000L
    private val sent = mutableListOf<Map<String, Any?>>()
    private val meter = SearchQualityMeter({ now }, sent::add)

    @Test
    fun oneRecordForAWordTypedLetterByLetter() {
        for (n in 1..5) {
            meter.started(n)
            now += 40
            meter.results(n)
        }
        now += 60
        meter.results(12)
        meter.ended()
        meter.chosen(2)
        meter.left()
        val r = sent.single()
        assertEquals(40L, r["first_ms"])
        assertEquals(100L, r["total_ms"])
        assertEquals(12, r["results"])
        assertEquals(2, r["chosen_rank"])
        assertEquals(5, r["length"])
    }

    @Test
    fun aSearchLeftWithoutAnyResultIsTheOneToKnow() {
        meter.started(8)
        now += 900
        meter.results(0)
        meter.ended()
        meter.left()
        assertNull(sent.single()["first_ms"])
        assertNull(sent.single()["chosen_rank"])
        assertEquals(0, sent.single()["results"])
    }

    @Test
    fun aSearchTriedAgainWithOtherWordsIsKnownWithoutTheWords() {
        fun search(rank: Int?) {
            meter.started(6)
            if (rank == null) meter.left() else meter.chosen(rank)
        }
        search(null)
        now += 5_000
        search(1) // the second try finds it
        now += 5_000
        search(null) // follows a success: a new search
        now += 31_000
        search(null) // too late to be the same need
        assertEquals(listOf(false, true, false, false), sent.map { it["reworded"] })
    }

    @Test
    fun nothingForTwoLettersOrForAnUnusedScreen() {
        meter.left()
        meter.started(2)
        meter.left()
        assertTrue(sent.isEmpty())
    }
}
