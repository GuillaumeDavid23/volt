package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.trip.DestinationCharge.Return
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationChargeTest {
    /** 60 % there, 60 % back, 15 % kept, a public charger 3 % away. */
    private val trip = DestinationCharge.Trip(20.0, 15.0, false, 10.0, 46.0, 7.4, 60.0, 3.0)
    private val yes = DestinationStay(OnSiteCharge.YES, returnPlanned = true)
    private val no = yes.copy(charge = OnSiteCharge.NO)

    private fun advise(s: DestinationStay, t: DestinationCharge.Trip = trip) = DestinationCharge.advise(s, t)

    @Test
    fun `a charger on site spares the public charge just before it`() {
        val short = trip.copy(withoutStopPercent = 11.0)
        assertEquals(10.0, advise(yes, short).arrivalPercent, 0.0)
        assertEquals("without an answer nothing changes", 15.0, advise(DestinationStay(), short).arrivalPercent, 0.0)
        assertEquals(
            "the driver's own reserve holds",
            15.0,
            advise(yes, short.copy(imposed = true)).arrivalPercent,
            0.0,
        )
        val far = short.copy(toPublicPercent = 9.0)
        assertEquals("a broken charger must leave a way out", 14.0, advise(yes, far).arrivalPercent, 0.0)
    }

    @Test
    fun `a stay counts for what it really gives`() {
        val night = advise(yes.copy(kw = 7.4, minutes = 600))
        assertEquals("never 100 percent", 80.0, night.leavingPercent!!, 0.0)
        assertEquals(Return.COVERED, night.back)
        val hour = advise(yes.copy(kw = 22.0, minutes = 60))
        assertEquals("the car limits the charger", 20 + 7.4 * 0.88 / 0.46, hour.leavingPercent!!, 0.1)
        assertEquals(Return.NEEDS_CHARGE, hour.back)
        assertNull("no power, no promise", advise(yes.copy(minutes = 600)).leavingPercent)
    }

    @Test
    fun `without a charger the way back is prepared`() {
        val back = advise(no)
        assertEquals(Return.NEEDS_CHARGE, back.back)
        assertEquals("a public charger is near", 15.0, back.arrivalPercent, 0.0)
        assertEquals("one is far", 32.0, advise(no, trip.copy(toPublicPercent = 22.0)).arrivalPercent, 0.0)
        val shortWay = trip.copy(returnPercent = 20.0, withoutStopPercent = 5.0)
        assertEquals("charging anyway: enough for both ways", 35.0, advise(no, shortWay).arrivalPercent, 0.0)
        val easy = trip.copy(withoutStopPercent = 70.0, returnPercent = 25.0)
        assertEquals(DestinationCharge.Advice(15.0, null, Return.COVERED), advise(no, easy))
        assertEquals("not knowing is not a yes", advise(no), advise(no.copy(charge = OnSiteCharge.UNKNOWN)))
        assertEquals(15.0, advise(no.copy(returnPlanned = false)).arrivalPercent, 0.0)
    }

    @Test
    fun `asked only when the answer changes the trip`() {
        val unsaid = DestinationStay(returnPlanned = true)
        assertFalse(DestinationCharge.worthAsking(unsaid, trip.copy(withoutStopPercent = 70.0, returnPercent = 25.0)))
        assertTrue(DestinationCharge.worthAsking(unsaid, trip.copy(withoutStopPercent = 5.0, returnPercent = 20.0)))
        assertTrue(
            "a stop only for the reserve",
            DestinationCharge.worthAsking(unsaid, trip.copy(withoutStopPercent = 5.0)),
        )
        assertFalse("already said", DestinationCharge.worthAsking(no, trip.copy(withoutStopPercent = 5.0)))
    }

    @Test
    fun `a stay is kept and the way back climbs what went down`() {
        val stay = DestinationStay(OnSiteCharge.YES, 3.7, 120, true)
        assertEquals(stay, DestinationStay.decode(stay.encode()))
        assertEquals(DestinationStay(), DestinationStay.decode(DestinationStay().encode()))
        assertNull(DestinationStay.decode("x"))
        val back = DestinationCharge.reversed(
            listOf(RouteSegment(1.0, 50.0, 30.0, 10.0), RouteSegment(2.0, 90.0, -5.0)),
        )
        assertEquals(listOf(2.0, 1.0), back.map { it.lengthKm })
        assertEquals(listOf(5.0, -30.0), back.map { it.elevationDeltaM })
        assertEquals(190.0, back[1].headingDeg, 0.0)
    }
}
