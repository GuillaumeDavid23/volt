package fr.hexoria.volt.ev.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunTest {
    private val none = FirstRunFacts()

    @Test
    fun freshInstallShowsFiveSteps() {
        val s = FirstRunState()
        assertEquals(FirstRunStep.entries, s.visible(none))
        assertEquals(FirstRunStep.PROFILE, s.screen(none))
        assertEquals(1 to 5, s.progress(none))
    }

    @Test
    fun everyOptionalStepCanBeSkippedAndIsOfferedLater() {
        var s = FirstRunState()
        for (step in listOf(FirstRunStep.PROFILE, FirstRunStep.VEHICLE, FirstRunStep.MAPS, FirstRunStep.TESTERS)) {
            assertEquals(step, s.screen(none))
            s = s.skip(step, none)
        }
        assertEquals(FirstRunStep.READY, s.screen(none))
        s = s.complete(FirstRunStep.READY, none)
        assertTrue(s.finished)
        assertNull(s.screen(none))
        assertEquals(4, s.laterInSettings.size)
    }

    @Test
    fun readyCannotBeSkipped() {
        assertThrows(IllegalArgumentException::class.java) {
            FirstRunState(current = FirstRunStep.READY).skip(FirstRunStep.READY, none)
        }
    }

    @Test
    fun resumesAtTheSameScreenAfterClosing() {
        val s = FirstRunState().complete(FirstRunStep.PROFILE, none).skip(FirstRunStep.VEHICLE, none)
        val again = FirstRunState.decode(s.encode())
        assertEquals(s, again)
        assertEquals(FirstRunStep.MAPS, again.screen(none))
    }

    @Test
    fun unreadableLineStartsAgain() {
        val lines = listOf(
            null,
            "",
            "firstrun-2;current=MAPS",
            "firstrun-1;current=NOPE;done=;skipped=;finished=false",
            "firstrun-1;current=MAPS;done=PROFILE,X;skipped=;finished=false",
            "firstrun-1;current=MAPS;done=;skipped=;finished=yes",
        )
        for (line in lines) {
            assertEquals(line.toString(), FirstRunState(), FirstRunState.decode(line))
        }
    }

    @Test
    fun existingInstallOnlySeesWhatIsMissing() {
        val facts = FirstRunFacts(hasVehicle = true, hasMaps = true)
        val s = FirstRunState()
        assertEquals(listOf(FirstRunStep.PROFILE, FirstRunStep.TESTERS, FirstRunStep.READY), s.visible(facts))
        val next = s.complete(FirstRunStep.PROFILE, facts)
        assertEquals(FirstRunStep.TESTERS, next.screen(facts))
        assertEquals(2 to 3, next.progress(facts))
    }

    @Test
    fun stepDoneHereStaysVisibleForBack() {
        // Once the vehicle is added in the flow, the device "has" one, but going back must still find the step.
        val s = FirstRunState().complete(FirstRunStep.PROFILE, none).complete(FirstRunStep.VEHICLE, none)
        val after = FirstRunFacts(hasProfile = true, hasVehicle = true)
        assertEquals(FirstRunStep.MAPS, s.screen(after))
        assertEquals(FirstRunStep.VEHICLE, s.back(after).screen(after))
    }

    @Test
    fun backOnFirstStepStays() {
        val s = FirstRunState()
        assertEquals(s, s.back(none))
        assertFalse(s.finished)
    }
}
