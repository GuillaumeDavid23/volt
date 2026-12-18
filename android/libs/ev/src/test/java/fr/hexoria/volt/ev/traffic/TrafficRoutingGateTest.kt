package fr.hexoria.volt.ev.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficRoutingGateTest {
    private fun summary(totalM: Double, unknownM: Double, observedEdges: Int, conflicting: Int = 0) =
        RouteTrafficSummary(
            totalM = totalM,
            freeFlowM = totalM - unknownM,
            slowM = 0.0,
            congestedM = 0.0,
            closedM = 0.0,
            unknownM = unknownM,
            confirmedClosures = 0,
            unconfirmedClosures = 0,
            conflictingEdges = conflicting,
            observedEdges = observedEdges,
            oldestDataAgeMs = null,
        )

    private val wellCovered = summary(10_000.0, 2_000.0, observedEdges = 20)
    private val validated = TrafficRoutingGate(switchOn = true, matchingValidated = true)

    @Test
    fun offByDefault() {
        val d = TrafficRoutingGate().decide(wellCovered)
        assertEquals(TrafficInfluence.OFF, d.influence)
        assertFalse(d.automaticClosures)
    }

    @Test
    fun unvalidatedMatchingOnlyDisplays() {
        val d = TrafficRoutingGate(switchOn = true).decide(wellCovered)
        assertEquals(TrafficInfluence.DISPLAY_ONLY, d.influence)
        assertFalse(d.automaticClosures)
        assertTrue(GateReason.MATCHING_NOT_VALIDATED in d.reasons)
    }

    @Test
    fun goodCoverageFreshAndConsistentInfluencesCost() {
        val d = validated.decide(wellCovered)
        assertEquals(TrafficInfluence.COST_AND_ETA, d.influence)
        assertTrue(d.automaticClosures)
        assertTrue(d.reasons.isEmpty())
    }

    @Test
    fun lowCoverageKeepsRouteChoice() {
        val d = validated.decide(summary(10_000.0, 7_000.0, observedEdges = 5))
        assertEquals(TrafficInfluence.ETA_ONLY, d.influence)
        assertFalse(d.automaticClosures)
        assertEquals(setOf(GateReason.LOW_COVERAGE), d.reasons)
    }

    @Test
    fun conflictingSourcesKeepRouteChoice() {
        val d = validated.decide(summary(10_000.0, 2_000.0, observedEdges = 20, conflicting = 3))
        assertEquals(TrafficInfluence.ETA_ONLY, d.influence)
        assertEquals(setOf(GateReason.CONFLICTING_SOURCES), d.reasons)
    }

    @Test
    fun noFreshDataOnlyDisplays() {
        val d = validated.decide(summary(10_000.0, 10_000.0, observedEdges = 0))
        assertEquals(TrafficInfluence.DISPLAY_ONLY, d.influence)
        assertTrue(GateReason.NO_FRESH_DATA in d.reasons)
    }
}
