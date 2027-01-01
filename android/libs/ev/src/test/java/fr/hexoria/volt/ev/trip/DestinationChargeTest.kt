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
            "a strict reserve holds",
            15.0,
            advise(yes, short.copy(imposed = true, strict = true)).arrivalPercent,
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
        assertEquals(DestinationCharge.Advice(15.0, null, Return.COVERED, 40.0), advise(no, easy))
        assertEquals("not knowing is not a yes", advise(no), advise(no.copy(charge = OnSiteCharge.UNKNOWN)))
        assertEquals(15.0, advise(no.copy(returnPlanned = false)).arrivalPercent, 0.0)
    }

    /** Two days in a flat without a charger, the car used there, public chargers only, then the way back. */
    @Test
    fun `the drives there are counted before a public charger is reached`() {
        val stay = no.copy(aroundKm = 40)
        val t = trip.copy(perKmPercent = 0.4)
        assertEquals("40 km, 3 % to the charger, 10 % left there", 29.0, advise(stay, t).arrivalPercent, 0.0)
        assertEquals("parked, the usual reserve does", 15.0, advise(no.copy(aroundKm = 0), t).arrivalPercent, 0.0)
        assertEquals(
            "not knowing is planned like a no",
            29.0,
            advise(stay.copy(charge = OnSiteCharge.UNKNOWN), t).arrivalPercent,
            0.0,
        )
        assertEquals(Return.NEEDS_CHARGE, advise(stay, t).back)
        assertEquals(
            "no way back, the drives still count",
            29.0,
            advise(stay.copy(returnPlanned = false), t).arrivalPercent,
            0.0,
        )
        assertEquals("never far above the reserve", 50.0, advise(stay.copy(aroundKm = 200), t).arrivalPercent, 0.0)
        val easy = t.copy(withoutStopPercent = 50.0, returnPercent = 25.0)
        assertEquals("enough for the way back alone", Return.COVERED, advise(no, easy).back)
        assertEquals("not after the drives", Return.NEEDS_CHARGE, advise(stay, easy).back)
        assertEquals(91.0, DestinationCharge.wayBackPercent(stay, t)!!, 0.0)
    }

    @Test
    fun `a long trip asks when the battery does not cover both ways`() {
        val unsaid = DestinationStay(returnPlanned = true)
        assertFalse("the way there would not change", DestinationCharge.worthAsking(unsaid, trip))
        assertTrue("the way back does", DestinationCharge.decidesWhatFollows(unsaid, trip))
        assertTrue(
            "its length is not known",
            DestinationCharge.decidesWhatFollows(unsaid, trip.copy(withoutStopPercent = 5.0, returnPercent = null)),
        )
        assertFalse(
            DestinationCharge.decidesWhatFollows(unsaid, trip.copy(withoutStopPercent = 70.0, returnPercent = 25.0)),
        )
        assertFalse("already said", DestinationCharge.decidesWhatFollows(no, trip))
    }

    @Test
    fun `a way back that cannot be judged is said`() {
        assertEquals("a charger is no promise", Return.TO_CHECK, advise(yes).back)
        assertEquals("no answer yet", Return.TO_CHECK, advise(DestinationStay(returnPlanned = true)).back)
        assertEquals("unknown length", Return.TO_CHECK, advise(no, trip.copy(returnPercent = null)).back)
        assertEquals(Return.NONE, advise(yes.copy(returnPlanned = false)).back)
        val plenty = trip.copy(withoutStopPercent = 40.0, returnPercent = 24.0)
        assertEquals("enough whatever the site gives", Return.COVERED, advise(yes, plenty).back)
        assertEquals(
            "a straight line is not a road",
            Return.TO_CHECK,
            advise(yes, plenty.copy(returnRough = true)).back,
        )
    }

    @Test
    fun `a way back counted on is watched and said once`() {
        val shortWay = trip.copy(returnPercent = 20.0, withoutStopPercent = 5.0)
        val needed = advise(no, shortWay).returnNeedsPercent!!
        assertEquals(35.0, needed, 0.0)
        val w = ReturnWatch()
        fun drive(from: Int, percent: Double) = (from..from + 130).count { w.update(it * 1000L, percent, needed) }
        assertEquals(0, drive(0, 34.0))
        assertEquals(1, drive(200, 28.0))
        assertEquals(0, drive(400, 20.0))
    }

    @Test
    fun `the time spent there is that visit's only`() {
        val stay = DestinationStay(OnSiteCharge.YES, 3.7, 120, true)
        assertEquals(stay, stay.asOf(3_600_000L))
        assertEquals(stay.copy(minutes = null), stay.asOf(7 * 86_400_000L))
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

    /** A charge of one point was planned just before a place where the car could be plugged in. */
    @Test
    fun `a few points short of the reserve are asked about and need no stop when it can charge there`() {
        val unsaid = DestinationStay()
        val short = trip.copy(withoutStopPercent = 14.0)
        assertTrue(DestinationCharge.worthAsking(unsaid, short))
        assertTrue(advise(yes, short).arrivalPercent <= 14.0)
        val own = trip.copy(withoutStopPercent = 19.0, wishPercent = 20.0, imposed = true)
        assertTrue("also with a reserve of their own", DestinationCharge.worthAsking(unsaid, own))
        assertEquals(10.0, advise(yes, own).arrivalPercent, 0.0)
        assertEquals("no charger there", 20.0, advise(no.copy(returnPlanned = false), own).arrivalPercent, 0.0)
        val stops = own.copy(withoutStopPercent = 4.0)
        assertEquals("a stop is needed: their reserve holds", 20.0, advise(yes, stops).arrivalPercent, 0.0)
        assertFalse(DestinationCharge.worthAsking(unsaid, own.copy(strict = true)))
        assertFalse("nothing is missing", DestinationCharge.worthAsking(unsaid, trip))
        assertFalse("a real shortage is not a question", DestinationCharge.worthAsking(unsaid, stops))
    }

    @Test
    fun `a stay is kept and the way back climbs what went down`() {
        val stay = DestinationStay(OnSiteCharge.YES, 3.7, 120, true)
        assertEquals(stay, DestinationStay.decode(stay.encode()))
        assertEquals(DestinationStay(), DestinationStay.decode(DestinationStay().encode()))
        assertNull(DestinationStay.decode("x"))
        val drives = DestinationStay(OnSiteCharge.NO, returnPlanned = true, aroundKm = 40)
        assertEquals(drives, DestinationStay.decode(drives.encode()))
        assertEquals("written by 6.1", drives.copy(aroundKm = null), DestinationStay.decode("NO;;;true"))
        assertNull("another visit, other drives", drives.asOf(2 * DestinationStay.VISIT_MS).aroundKm)
        val back = DestinationCharge.reversed(
            listOf(RouteSegment(1.0, 50.0, 30.0, 10.0), RouteSegment(2.0, 90.0, -5.0)),
        )
        assertEquals(listOf(2.0, 1.0), back.map { it.lengthKm })
        assertEquals(listOf(5.0, -30.0), back.map { it.elevationDeltaM })
        assertEquals(190.0, back[1].headingDeg, 0.0)
    }

    @Test
    fun `the way back needs a level on arriving unless the site gives it`() {
        fun need(s: DestinationStay, t: DestinationCharge.Trip = trip) = DestinationCharge.wayBackPercent(s, t)
        assertEquals(75.0, need(no)!!, 0.0)
        assertEquals("a straight line is not a road", 80.0, need(no, trip.copy(returnRough = true))!!, 0.0)
        assertEquals("no answer is no charger", 75.0, need(DestinationStay(returnPlanned = true))!!, 0.0)
        assertEquals("a night there", 0.0, need(yes.copy(kw = 7.4, minutes = 600))!!, 0.0)
        assertNull("nobody knows how much", need(yes))
        assertNull(need(no.copy(returnPlanned = false)))
        assertNull(need(no, trip.copy(returnPercent = null)))
    }

    @Test
    fun `the way back from a town is asked about only with a low battery`() {
        val unsaid = DestinationStay(returnPlanned = true)
        assertTrue(DestinationCharge.wayBackDecides(unsaid, trip))
        assertTrue("whatever home is", DestinationCharge.wayBackDecides(DestinationStay(), trip))
        val easy = trip.copy(withoutStopPercent = 75.0)
        assertFalse("enough for both ways", DestinationCharge.wayBackDecides(unsaid, easy))
        assertFalse("said once", DestinationCharge.wayBackDecides(unsaid.answered(true), trip))
        assertFalse(DestinationCharge.wayBackDecides(unsaid.answered(false), trip))
        val nextWeek = unsaid.answered(false).asOf(2 * DestinationStay.VISIT_MS)
        assertTrue("another visit", DestinationCharge.wayBackDecides(nextWeek, trip))
        assertFalse("the car charges there", DestinationCharge.wayBackDecides(yes, trip))
    }

    @Test
    fun `a yes about a town keeps enough for the way back and a no only the reserve`() {
        val short = trip.copy(returnPercent = 20.0, withoutStopPercent = 5.0)
        assertTrue(DestinationCharge.wayBackWorthAsking(DestinationStay(), short))
        assertEquals(35.0, advise(DestinationStay().answered(true), short).arrivalPercent, 0.0)
        val none = advise(DestinationStay(returnPlanned = true).answered(false), short)
        assertEquals(DestinationCharge.Advice(15.0, null, Return.NONE), none)
        assertFalse("a charger is near: the same plan", DestinationCharge.wayBackWorthAsking(DestinationStay(), trip))
    }
}
