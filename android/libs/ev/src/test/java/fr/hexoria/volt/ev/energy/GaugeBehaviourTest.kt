package fr.hexoria.volt.ev.energy

import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GaugeBehaviourTest {
    /** 15 points driven at 0.5 kWh each; [level] is what the gauge shows for the points really used. */
    private fun drive(coverage: Double = 1.0, sigma: Double = 0.0, points: Int = 15, level: (Double) -> Double) =
        GaugeWatch().run {
            for (i in 0..points * 10) {
                val used = i / 10.0
                observe(level(used), i * 10_000L, ObservedEnergy(used * 0.5, coverage, sigma))
            }
            finish()
        }

    @Test
    fun anExactGaugeHidesNothing() {
        val trip = drive { 80 - it }!!
        assertEquals(0.0, trip.hiddenPoints, 1e-6)
        assertEquals(0.5, trip.kwhPerPoint, 1e-6)
        assertEquals(0.1, trip.stepPoints, 1e-6)
        assertEquals(10.0, trip.changeEveryS, 1e-6)
    }

    @Test
    fun aWholePercentGaugeIsNotTakenForALateOne() {
        val trip = drive { floor(80.4 - it) }!!
        assertEquals(0.0, trip.hiddenPoints, 0.11)
        assertEquals(1.0, trip.stepPoints, 1e-6)
    }

    @Test
    fun aLateGaugeIsMeasured() {
        val trip = drive { used -> 80 - (used - 2.0 * minOf(used, 15 - used, 3.0) / 3.0) }!!
        assertEquals(2.0, trip.hiddenPoints, 0.05)
    }

    @Test
    fun incompleteEvidenceTeachesNothing() {
        assertNull(drive(coverage = 0.8) { 80 - it })
        assertNull(drive(sigma = 1.0) { 80 - it })
        assertNull(drive(points = 5) { 80 - it })
        assertNull("charged on the way", drive { if (it > 9) 90 - it else 80 - it })
        assertNull(GaugeWatch().finish())
        val withoutMeter = GaugeWatch()
        for (i in 0..200) withoutMeter.observe(80 - i / 10.0, i * 10_000L, null)
        assertNull(withoutMeter.finish())
    }

    @Test
    fun eachTripReplacesTheDoubtALittle() {
        val exact = GaugeTrip(0.0, 0.5, 0.1, 10.0)
        val once = GaugeBehaviour().plus(exact)
        val often = (1..20).fold(GaugeBehaviour()) { known, _ -> known.plus(exact) }
        assertEquals(1.0, GaugeBehaviour().lagPoints, 1e-9)
        assertTrue(once.lagPoints in 0.7..0.9)
        assertTrue(often.lagPoints < 0.35)
        assertEquals("absurd trip", often, often.plus(GaugeTrip(9.0, 0.5, 0.1, 10.0)))
    }

    /** A level falling too fast is never supposed: it would hide a real extra consumption. */
    @Test
    fun aGaugeAheadOfTheEnergyIsOnlyLearned() {
        val late = GaugeTrip(1.0, 0.5, 0.1, 10.0)
        val early = GaugeTrip(-1.0, 0.5, 0.1, 10.0)
        assertEquals(0.0, GaugeBehaviour().leadPoints, 0.0)
        assertEquals(0.0, GaugeBehaviour(List(5) { late }).leadPoints, 0.0)
        val learned = GaugeBehaviour(List(GaugeBehaviour.MAX_TRIPS) { early })
        assertTrue(learned.leadPoints > 0.9)
        assertTrue(learned.lagPoints < 0.35)
    }
}
