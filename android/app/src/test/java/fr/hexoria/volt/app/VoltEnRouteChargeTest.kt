package fr.hexoria.volt.app

import fr.hexoria.volt.ev.charge.ArrivalNow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltEnRouteChargeTest {
    @After
    fun forget() {
        VoltEnRouteCharge.nextStopArrival = null
        VoltEnRouteCharge.arrivalAfterCharges = null
    }

    /** « 34 %, 16 %, 34 % » at a new route: the preparation's figure came back until the next update. */
    @Test
    fun aNewRouteKeepsTheArrivalsUntilTheyAreWorkedOutAgain() {
        val live = ArrivalNow(0, 40.0, 34.0, 28.0, atStop = true)
        VoltEnRouteCharge.nextStopArrival = live
        VoltEnRouteCharge.arrivalAfterCharges = 23.0
        VoltEnRouteCharge.onRouteBuilt()
        assertEquals(live, VoltEnRouteCharge.nextStopArrival)
        assertEquals(23.0, VoltEnRouteCharge.arrivalAfterCharges!!, 0.0)
    }
}
