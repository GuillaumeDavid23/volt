package fr.hexoria.volt.ev.charge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargeCompromiseTest {
    /** [arrivals] every five minutes from [first], the prudent case [spread] points lower. */
    private fun choices(first: Int, spread: Double, vararg arrivals: Int) = arrivals.mapIndexed { i, percent ->
        val minutes = first + 5 * i
        DepartureChoice(minutes, percent.toDouble(), percent - spread, 0, minutes * 60 + 7_800.0, 4.6 + 2.7 * i)
    }

    /** The reference case of the 48 kWh Kona: 14, 19, 24 or 29 minutes. */
    private val kona = choices(14, 6.0, 15, 24, 33, 37)

    @Test
    fun theReferenceChargeIsTwentyFourMinutes() {
        val advice = ChargeCompromise.advise(kona)!!
        assertEquals(24, advice.choice.minutes)
        assertEquals(10, advice.minutes)
        assertEquals(18.0, advice.points, 1e-9)
        assertEquals(5.4, advice.costEur!!, 1e-9)
        assertEquals(LongerReason.MORE_RANGE, advice.reason)
        assertEquals("the order does not matter", advice, ChargeCompromise.advise(kona.reversed()))
    }

    @Test
    fun aSlowingChargerIsWorthNoWaitUnlessTheMarginIsThin() {
        // Past 80 %: five minutes give three or four points.
        val slow = choices(16, 3.0, 16, 19, 23, 24)
        assertNull(ChargeCompromise.advise(slow))
        val thin = ChargeCompromise.advise(choices(16, 10.0, 16, 19, 23, 24))!!
        assertEquals(26, thin.choice.minutes)
        assertEquals(LongerReason.SAFER, thin.reason)
        assertNull("no short wait is enough", ChargeCompromise.advise(choices(16, 10.0, 11, 12, 13, 24)))
    }

    @Test
    fun aComfortableArrivalAsksForNothing() {
        assertNull(ChargeCompromise.advise(choices(11, 5.0, 26, 34, 43, 51)))
        assertNull(ChargeCompromise.advise(emptyList()))
        assertNull(ChargeCompromise.advise(kona.take(1)))
    }

    @Test
    fun aChargeAtTheDestinationMakesRangeUselessButNotTheMargin() {
        assertNull(ChargeCompromise.advise(choices(14, 4.0, 15, 24, 33), chargeThere = true))
        val thin = ChargeCompromise.advise(choices(14, 10.0, 16, 21, 24), chargeThere = true)!!
        assertEquals(LongerReason.SAFER, thin.reason)
        assertEquals(19, thin.choice.minutes)
        val fast = choices(14, 10.0, 15, 24, 33)
        assertEquals(24, ChargeCompromise.advise(fast)!!.choice.minutes)
        assertEquals(19, ChargeCompromise.advise(fast, chargeThere = true)!!.choice.minutes)
    }

    @Test
    fun aStopLessWinsOnlyWithoutArrivingLater() {
        val two = DepartureChoice(20, 15.0, 11.0, 1, 12_000.0)
        val one = DepartureChoice(38, 16.0, 11.0, 0, 11_700.0)
        val advice = ChargeCompromise.advise(listOf(two, one))!!
        assertEquals(LongerReason.AVOIDS_STOP, advice.reason)
        assertEquals(one, advice.choice)
        assertNull(ChargeCompromise.advise(listOf(two, one.copy(totalS = 12_600.0))))
    }

    @Test
    fun aPriceNotKnownIsNeverZero() {
        assertNull(ChargeCompromise.advise(kona.map { it.copy(costEur = null) })!!.costEur)
        assertNull(ChargeCompromise.advise(listOf(kona[0].copy(costEur = null)) + kona.drop(1))!!.costEur)
    }
}
