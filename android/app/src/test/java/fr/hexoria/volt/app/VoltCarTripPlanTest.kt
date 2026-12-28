package fr.hexoria.volt.app

import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.StopAhead
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltCarTripPlanTest {
    private val plan = VoltCarTripPlan(RuntimeEnvironment.getApplication())
    private val live = ArrivalNow(0, 80.0, 15.0, 11.0, atStop = true)
    private val prepared =
        NavTripSummary.compute(0L, 7200, 150.0, listOf(StopAhead("IONITY", 80.0, 25.0, 1800)), null)

    @After
    fun clear() {
        VoltEnRouteCharge.nextStopArrival = null
        VoltEnRouteCharge.arrivalAfterCharges = null
    }

    @Test
    fun `the car never shows a level of the preparation`() {
        assertNull(plan.live(prepared).next?.plannedArrivalSocPercent)
        assertEquals("IONITY", plan.live(prepared).next?.name)
        assertNull(plan.arrivalAfterCharges())
    }

    @Test
    fun `the levels are those worked out from the battery now`() {
        VoltEnRouteCharge.nextStopArrival = live
        VoltEnRouteCharge.arrivalAfterCharges = 42.0
        assertEquals(live.percent, plan.live(prepared).next?.plannedArrivalSocPercent)
        assertEquals(42.0, plan.arrivalAfterCharges()!!, 0.0)
    }
}
