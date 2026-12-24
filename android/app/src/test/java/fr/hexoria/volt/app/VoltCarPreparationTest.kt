package fr.hexoria.volt.app

import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.trip.PrepState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the car says of the preparation: work in progress never looks ready, and a doubt is always told. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltCarPreparationTest {
    private fun state(state: PrepState, canStart: Boolean, full: Boolean = false) =
        VoltCarPreparationSource.state(ApplicationProvider.getApplicationContext(), state, canStart, full)

    private val direct = ChargePlan(true, emptyList(), 40.0, 3600.0, 0.0)

    @Test
    fun workInProgressIsOneAndTheSameStateForTheCar() {
        val states = listOf(
            PrepState.Routing(1),
            PrepState.WaitingForStations(2),
            PrepState.Planning(3, chargingNeeded = true),
            PrepState.Finalizing(4, direct),
        ).map { state(it, canStart = false) }
        assertEquals(1, states.toSet().size)
        assertFalse(states.first().canStart())
        assertEquals("Vérification de l'autonomie et des recharges…", states.first().text())
    }

    @Test
    fun anUnknownLevelIsAsked() {
        val asked = state(PrepState.NeedsBattery(2, null), canStart = false)
        assertTrue(asked.asksLevel())
        assertFalse(asked.canStart())
    }

    @Test
    fun aReadyTripCarriesItsGeneration() {
        val ready = state(PrepState.Ready(7, direct, null), canStart = true)
        assertEquals(7, ready.generation())
        assertFalse(ready.warning())
        assertEquals("Aucune recharge nécessaire", ready.text())
        assertEquals(
            "Aucune recharge nécessaire · ⚠ marges serrées · batterie supposée pleine",
            state(PrepState.Ready(7, direct.copy(lowFirstLeg = true), null), canStart = true, full = true).text(),
        )
    }

    @Test
    fun aTripOutOfRangeOrUncheckedIsAWarning() {
        PrepState.Reason.entries.forEach {
            val state = state(PrepState.Unreachable(3, it), canStart = true)
            assertTrue(state.warning())
            assertTrue(state.text()!!.startsWith("⚠"))
        }
    }

    @Test
    fun aCarWithoutABatteryHasNothingToCheck() {
        val idle = state(PrepState.Idle, canStart = true)
        assertTrue(idle.canStart())
        assertNull(idle.text())
    }
}
