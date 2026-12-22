package fr.hexoria.volt.ev.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceGuardTest {
    private val seen = mutableListOf<Pair<TracePoint, Boolean>>()
    private val guard = TraceGuard { p, visible -> seen += p to visible }

    /** About 100 m a step along a meridian. */
    private fun at(step: Int) = TracePoint(step * 1000L, 49.0 + step * 0.00089, 2.0, emptyMap())

    private fun drive(steps: IntRange) = steps.forEach { guard.add(at(it)) }

    private fun visible() = seen.filter { it.second }.map { (it.first.timeMs / 1000).toInt() }

    @Test
    fun bothEndsAreHiddenAndNothingIsLost() {
        guard.begin(emptyList())
        drive(0..50)
        guard.finish()
        assertEquals(6, visible().first())
        assertEquals(44, visible().last())
        assertEquals((0..50).toList(), seen.map { (it.first.timeMs / 1000).toInt() }.sorted())
    }

    @Test
    fun homeIsHiddenAlsoWhenDrivingPast() {
        guard.begin(listOf(at(25).lat to at(25).lon))
        drive(0..50)
        guard.finish()
        assertTrue(visible().none { it in 20..30 })
        assertTrue(15 in visible() && 35 in visible())
    }

    @Test
    fun reachingAPlannedChargerIsKeptUnlessItIsNearHome() {
        val charger = at(50).lat to at(50).lon
        guard.begin(emptyList())
        guard.plannedChargers(listOf(charger))
        drive(0..50)
        guard.finish()
        assertEquals(50, visible().last())
        seen.clear()
        guard.begin(listOf(at(52).lat to at(52).lon))
        guard.plannedChargers(listOf(charger))
        drive(0..50)
        guard.finish()
        assertTrue(visible().last() < 47)
    }

    @Test
    fun aShortTripShowsNothing() {
        guard.begin(emptyList())
        drive(0..5)
        guard.finish()
        assertEquals(emptyList<Int>(), visible())
        assertEquals(6, seen.size)
    }

    @Test
    fun aLongStopDoesNotGrowWithoutLimit() {
        guard.begin(emptyList())
        drive(0..10)
        repeat(TraceGuard.MAX_WAITING + 100) { guard.add(at(10)) }
        assertTrue(seen.size >= 100)
        assertTrue(visible().all { it <= 4 || it in 6..10 })
    }
}
