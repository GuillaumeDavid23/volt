package fr.hexoria.volt.ev.search

import fr.hexoria.volt.ev.search.CarSearchTrace.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class CarSearchTraceTest {
    private var now = 0L
    private val lines = mutableListOf<String>()
    private val trace = CarSearchTrace({ now }, { lines += it })

    @Test
    fun `a dictation that never reaches the app is told apart`() {
        assertEquals(Verdict.NEVER_OPENED, trace.verdict)
        trace.opened(false, "gearhead")
        trace.templateSent()
        now = 9000
        trace.hidden()
        assertEquals(Verdict.NO_TEXT, trace.verdict)
        assertEquals("aa.search hidden after 9000 ms: 0 texts, 0 submits, 1 templates, NO_TEXT", lines.last())
    }

    @Test
    fun `each later step has its own verdict`() {
        trace.opened(false, "gearhead")
        trace.submitted(9, "host")
        trace.searchStarted(true)
        assertEquals(Verdict.NO_ANSWER, trace.verdict)
        trace.results(0)
        assertEquals(Verdict.NOTHING_FOUND, trace.verdict)
        trace.results(4)
        assertEquals(Verdict.RESULTS, trace.verdict)
    }

    @Test
    fun `typing logs one line, not one per letter`() {
        trace.opened(false, "gearhead")
        repeat(20) { trace.textChanged(it + 1) }
        trace.searchStarted(true)
        repeat(5) { trace.results(it + 1) }
        assertEquals(3, lines.size)
    }
}
