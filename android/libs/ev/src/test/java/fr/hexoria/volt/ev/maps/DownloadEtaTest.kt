package fr.hexoria.volt.ev.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadEtaTest {
    @Test
    fun steadyDownloadGivesATime() {
        val eta = DownloadEta()
        for (s in 0..20) eta.add(s * 1000L, s * 1_000_000L)
        // 1 MB/s, 80 MB left.
        assertEquals(80L, eta.secondsLeft(100_000_000L))
    }

    @Test
    fun tooEarlyOrUnsteadyGivesNothing() {
        val eta = DownloadEta()
        for (s in 0..5) eta.add(s * 1000L, s * 1_000_000L)
        assertNull(eta.secondsLeft(100_000_000L))
        val bursty = DownloadEta()
        for (s in 0..10) bursty.add(s * 1000L, s * 100_000L)
        for (s in 11..20) bursty.add(s * 1000L, 1_000_000L + (s - 10) * 3_000_000L)
        assertNull(bursty.secondsLeft(100_000_000L))
        assertNull(DownloadEta().secondsLeft(10))
    }
}
