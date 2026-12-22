package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.charge.ChargeWatch.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeWatchTest {
    private val watch = ChargeWatch(reservePercent = 15.0, stopReservePercent = 10.0)
    private var t = 0L
    private var km = 60.0

    /** Drives [seconds] at 90 km/h with the arrival at [percent]; the verdicts met, in order, without repeats. */
    private fun drive(seconds: Int, percent: Double, last: Double? = 40.0, atStop: Boolean = false): List<Verdict> {
        val out = mutableListOf<Verdict>()
        repeat(seconds) {
            t += 1000
            km -= 0.025
            val v = watch.update(ArrivalNow(t, km, percent, percent - 4, atStop), last)
            if (out.lastOrNull() != v) out += v
        }
        return out
    }

    @Test
    fun theTripOfTheBrief() {
        // 19 % planned, reserve 15 %, now 12 %: stations are looked for at once, the driver told when it lasts.
        assertEquals(listOf(Verdict.NOTHING), drive(300, 19.0))
        assertEquals(listOf(Verdict.SEARCH), drive(110, 12.0))
        assertEquals(listOf(Verdict.SEARCH, Verdict.PROPOSE), drive(30, 12.0))
        assertEquals(ChargeNeed.COMFORT, watch.need)
    }

    @Test
    fun aPassingDipSaysNothing() {
        drive(300, 16.0)
        assertEquals(listOf(Verdict.SEARCH), drive(60, 14.5))
        assertEquals(listOf(Verdict.NOTHING), drive(120, 17.0))
        assertEquals("a new dip starts from zero", listOf(Verdict.SEARCH), drive(100, 14.5))
    }

    @Test
    fun theLastUsefulStationDoesNotWait() {
        drive(300, 19.0)
        assertEquals(listOf(Verdict.PROPOSE), drive(1, 14.0, last = 5.0))
    }

    @Test
    fun aBreakdownRiskIsSaidWithinHalfAMinute() {
        drive(300, 19.0)
        assertEquals(listOf(Verdict.SEARCH, Verdict.PROPOSE), drive(35, 4.0))
        assertEquals(ChargeNeed.BREAKDOWN, watch.need)
    }

    @Test
    fun aRefusalHoldsUntilItGetsClearlyWorse() {
        drive(300, 19.0)
        drive(150, 13.0)
        watch.refused(13.0)
        assertEquals(listOf(Verdict.NOTHING), drive(600, 12.0))
        assertEquals("even as the last station comes", listOf(Verdict.NOTHING), drive(10, 12.0, last = 3.0))
        assertTrue(Verdict.PROPOSE in drive(150, 9.9))
        watch.refused(9.9)
        assertTrue("comfort became a risk", Verdict.PROPOSE in drive(60, 4.5))
    }

    @Test
    fun aShortArrivalKnownBeforeLeavingIsNotQuestioned() {
        assertEquals(listOf(Verdict.NOTHING), drive(600, 12.0))
        assertEquals(listOf(Verdict.SEARCH, Verdict.PROPOSE), drive(200, 9.0))
    }

    @Test
    fun aDropBetweenTheSheetAndTheFirstEstimateWasNeverAccepted() {
        fun first(planned: Double?): List<Verdict> {
            val w = ChargeWatch(15.0, 10.0) { planned }
            return (0..200).map { w.update(ArrivalNow(it * 1000L, 60 - it * 0.025, 12.0, 8.0), 40.0) }.distinct()
        }
        assertEquals(listOf(Verdict.SEARCH, Verdict.PROPOSE), first(19.0))
        assertEquals("shown short before leaving", listOf(Verdict.NOTHING), first(13.0))
        assertEquals("nothing was shown", listOf(Verdict.NOTHING), first(null))
    }

    @Test
    fun aRecoveredArrivalWithdrawsTheProposal() {
        drive(300, 19.0)
        drive(150, 13.0)
        assertEquals(listOf(Verdict.NOTHING, Verdict.WITHDRAW, Verdict.NOTHING), drive(90, 18.0))
    }

    @Test
    fun theNextPlannedStopHasItsOwnReserve() {
        assertEquals(listOf(Verdict.NOTHING), drive(300, 12.0, atStop = true))
        assertTrue(Verdict.PROPOSE in drive(200, 8.0, atStop = true))
    }

    @Test
    fun afterAnAddedStopTheTripIsJudgedAfresh() {
        drive(300, 19.0)
        drive(150, 12.0)
        watch.restart()
        assertEquals(listOf(Verdict.NOTHING), drive(300, 24.0))
    }
}
