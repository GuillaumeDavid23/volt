package fr.hexoria.volt.ev.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoiceBenchTest {
    @Test
    fun percentilesByNearestRank() {
        val s = LatencyStats.of((1L..100L).toList())
        assertEquals(LatencyStats(100, 50, 95, 99, 100), s)
        assertEquals(LatencyStats(1, 7, 7, 7, 7), LatencyStats.of(listOf(7)))
        assertEquals(LatencyStats(2, 10, 30, 30, 30), LatencyStats.of(listOf(30, -1, 10)))
        val empty = LatencyStats.of(emptyList())
        assertEquals(0, empty.count)
        assertNull(empty.p99)
    }

    @Test
    fun fallbackChainPrefersChoiceThenDefaultThenFrenchEngines() {
        val g = ExternalTtsEngines.GOOGLE.packageName
        val s = ExternalTtsEngines.SAMSUNG.packageName
        val m = ExternalTtsEngines.MARMALADE.packageName
        val other = "org.example.tts"
        assertEquals(listOf(m, s, g, other), ExternalTtsEngines.fallbackChain(m, s, listOf(other, g, s, m)))
        assertEquals(listOf(s, g, other), ExternalTtsEngines.fallbackChain("uninstalled", s, listOf(other, g, s)))
        assertEquals(listOf(other), ExternalTtsEngines.fallbackChain(null, null, listOf(other)))
        assertEquals(emptyList<String>(), ExternalTtsEngines.fallbackChain(m, g, emptyList()))
    }

    @Test
    fun corpusIsUsable() {
        assertEquals(14, VoiceBenchCorpus.PHRASES.size)
        assertEquals(VoiceBenchCorpus.PHRASES.size, VoiceBenchCorpus.PHRASES.toSet().size)
    }
}
