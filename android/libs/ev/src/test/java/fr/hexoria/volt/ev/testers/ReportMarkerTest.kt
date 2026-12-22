package fr.hexoria.volt.ev.testers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportMarkerTest {
    private val now = 10 * ReportMarker.KEEP_MS

    @Test
    fun aMarkerSurvivesARestartOfTheApp() {
        val m = ReportMarker(now - 1, mapOf("remaining_km" to 12.5, "navigating" to true), mapOf("lat" to 49.9))
        assertEquals(listOf(m), ReportMarker.decode(ReportMarker.encode(listOf(m)), now))
    }

    @Test
    fun oldAndUnreadableMarkersAreDropped() {
        val old = ReportMarker(now - ReportMarker.KEEP_MS, emptyMap(), emptyMap())
        assertTrue(ReportMarker.decode(ReportMarker.encode(listOf(old)), now).isEmpty())
        assertTrue(ReportMarker.decode("{broken", now).isEmpty())
        assertTrue(ReportMarker.decode(null, now).isEmpty())
    }

    @Test
    fun onlyTheLastOnesAreKept() {
        val many = (1L..30L).map { ReportMarker(now - 100 + it, emptyMap(), emptyMap()) }
        val kept = ReportMarker.decode(ReportMarker.encode(many), now)
        assertEquals(ReportMarker.MAX, kept.size)
        assertEquals(many.last().timeMs, kept.last().timeMs)
    }
}
