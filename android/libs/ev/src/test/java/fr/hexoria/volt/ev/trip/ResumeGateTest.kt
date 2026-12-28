package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.trip.ResumeGate.Answer
import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeGateTest {
    private val gate = ResumeGate()

    @Test
    fun startWaitsForTheTripButNotForEver() {
        assertEquals(Answer.WAIT, gate.look(true, 1_000))
        assertEquals(Answer.WAIT, gate.look(true, 1_000 + ResumeGate.PATIENCE_MS - 1))
        assertEquals(Answer.ANYWAY, gate.look(true, 1_000 + ResumeGate.PATIENCE_MS))
        assertEquals(Answer.OPEN, gate.look(false, 1_001 + ResumeGate.PATIENCE_MS))
    }

    /** The car drove on once everything was ready: the route built again from it is waited for from its own start. */
    @Test
    fun aNewWaitStartsFromZero() {
        gate.look(true, 0)
        gate.look(false, 10_000)
        assertEquals(Answer.WAIT, gate.look(true, 10 * ResumeGate.PATIENCE_MS))
        gate.reset()
        assertEquals(Answer.WAIT, gate.look(true, 20 * ResumeGate.PATIENCE_MS))
    }
}
