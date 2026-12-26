package fr.hexoria.volt.ev.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstRunTest {
    private val none = FirstRunFacts()
    private val testBuild = FirstRunFacts(testersOpen = true)

    @Test
    fun freshInstallShowsThreeScreensThenTheMap() {
        for (facts in listOf(none, testBuild)) {
            var s = FirstRunState()
            FirstRunStep.entries.forEachIndexed { i, step ->
                assertEquals(step, s.screen(facts))
                assertEquals(i + 1 to 3, s.progress(facts))
                s = s.next(facts)
            }
            assertTrue(s.finished)
            assertNull(s.screen(facts))
        }
    }

    @Test
    fun resumesAtTheSameScreenAfterClosing() {
        val s = FirstRunState().next(none).next(none)
        val again = FirstRunState.decode(s.encode())
        assertEquals(s, again)
        assertEquals(FirstRunStep.MAPS, again.screen(none))
        assertEquals(FirstRunState(), FirstRunState.decode(FirstRunState().encode()))
    }

    @Test
    fun unreadableLineStartsAgain() {
        val lines = listOf(
            null,
            "",
            "firstrun-1;current=MAPS;done=;skipped=;finished=true",
            "firstrun-2;current=MAPS",
            "firstrun-2;current=NOPE;answered=;finished=false",
            "firstrun-2;current=MAPS;answered=WELCOME,X;finished=false",
            "firstrun-2;current=MAPS;answered=;finished=yes",
        )
        for (line in lines) assertEquals(line.toString(), FirstRunState(), FirstRunState.decode(line))
    }

    @Test
    fun existingInstallOnlySeesWhatItLacks() {
        val equipped = FirstRunFacts(hasVehicle = true, hasMaps = true)
        assertNull(FirstRunState().screen(equipped))
        // The tester choice alone, once: this is what an update of a private build shows.
        val tester = equipped.copy(testersOpen = true)
        assertEquals(listOf(FirstRunStep.WELCOME), FirstRunState().visible(tester))
        assertTrue(FirstRunState().next(tester).finished)
        // Maps but no vehicle: the presentation would come too late.
        assertEquals(FirstRunStep.VEHICLE, FirstRunState().screen(FirstRunFacts(hasMaps = true)))
    }

    @Test
    fun anAnsweredScreenStaysReachableWithBack() {
        val s = FirstRunState().next(testBuild).next(testBuild)
        // The vehicle was added and the invitation accepted on the way.
        val after = FirstRunFacts(hasVehicle = true)
        assertEquals(FirstRunStep.MAPS, s.screen(after))
        val vehicle = s.back(after)
        assertEquals(FirstRunStep.VEHICLE, vehicle?.screen(after))
        assertEquals(FirstRunStep.WELCOME, vehicle?.back(after)?.screen(after))
        assertNull(vehicle?.back(after)?.back(after))
    }

    @Test
    fun aMapDownloadedMeanwhileEndsTheFlow() {
        val s = FirstRunState().next(none).next(none)
        assertNull(s.screen(FirstRunFacts(hasVehicle = true, hasMaps = true)))
        assertTrue(s.next(FirstRunFacts(hasVehicle = true, hasMaps = true)).finished)
    }
}
