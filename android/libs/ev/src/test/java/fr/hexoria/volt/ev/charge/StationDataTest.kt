package fr.hexoria.volt.ev.charge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StationDataTest {
    @Test
    fun aListenerGetsTheCurrentStateAtOnceThenEveryChange() {
        val status = StationDataStatus()
        status.set(StationData.loaded(44480, "2026-12-15"))
        val seen = mutableListOf<StationData>()
        // Added after the pack loaded (campaign 4, N1 order): the state is not missed.
        status.addListener { seen += it }
        assertEquals(listOf<StationData>(StationData.Available(44480, "2026-12-15")), seen)
        status.set(StationData.Available(44500, "2026-12-20"))
        assertEquals(StationData.Available(44500, "2026-12-20"), seen.last())
    }

    @Test
    fun anEmptyPackIsUnavailable() {
        assertTrue(StationData.loaded(0, "2026-12-15") is StationData.Unavailable)
    }

    @Test
    fun retryOnlyAfterAFailure() {
        val status = StationDataStatus()
        assertEquals(StationData.Loading, status.state)
        assertFalse(status.retry())
        status.set(StationData.Error("out of memory"))
        assertTrue(status.retry())
        assertEquals(StationData.Loading, status.state)
        status.set(StationData.Unavailable("no usable pack"))
        assertTrue(status.retry())
        status.set(StationData.loaded(10, null))
        assertFalse(status.retry())
        assertTrue(status.state is StationData.Available)
    }
}
