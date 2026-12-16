package fr.hexoria.volt.ev.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceScenarioTest {
    @Test
    fun stepsAreOrderedAndFitTheDuration() {
        val times = VoiceScenario.STEPS.map { it.atMs }
        assertEquals(times.sorted(), times)
        assertTrue(times.last() < VoiceScenario.DURATION_MS)
    }

    @Test
    fun coversPreemptionAndRecalculation() {
        val steps = VoiceScenario.STEPS
        val forced = steps.filterIsInstance<ScenarioStep.ForceAnnounce>().single()
        val nextGuidance = steps.filterIsInstance<ScenarioStep.Guidance>().first { it.atMs > forced.atMs }
        assertEquals(
            AnnouncementKind.MANEUVER_NOW,
            NavAnnouncementPlanner.plan(
                listOf(nextGuidance.text),
                TurnContext(0, 1, null, false),
                AssistanceLevel.FULL,
                0,
            )!!.key.kind,
        )
        assertTrue(steps.any { it is ScenarioStep.Recalculation })
        // Announcement ids are unique, so the repeat guard never hides a step.
        val ids = steps.mapNotNull {
            (it as? ScenarioStep.Announce)?.announcement?.id ?: (it as? ScenarioStep.ForceAnnounce)?.announcement?.id
        }
        assertEquals(ids.size, ids.toSet().size)
    }
}
