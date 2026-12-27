package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The driver walks away from the charger with the phone: the car stays there, until it drives. */
class ParkedCarTest {
    private val spot = 48.0 to 2.0
    private val car = ParkedCar()
    private var seconds = 0L

    /** One position a second, [meters] north of the charger. */
    private fun at(meters: Double, speedMps: Double) =
        car.staysAt(spot, LevelWatch.Fix(++seconds * 1000, 48.0 + meters / 111_195.0, 2.0, speedMps))

    @Test
    fun `a walk to the restaurant and back leaves the car at the charger`() {
        assertFalse("at the car the phone tells its position", at(10.0, 0.0))
        (40..400 step 2).forEach { assertTrue("$it m away", at(it.toDouble(), 1.4)) }
        repeat(1200) { assertTrue("at the table", at(400.0, 0.0)) }
        (400 downTo 40 step 2).forEach { assertTrue("$it m, coming back", at(it.toDouble(), 1.5)) }
        assertFalse(at(20.0, 1.0))
    }

    @Test
    fun `a car driving off is followed at its first fast position`() {
        assertFalse(at(5.0, 0.0))
        assertFalse(at(20.0, 5.0))
        assertFalse(at(60.0, 9.0))
        // A red light down the road is not a driver on foot.
        repeat(60) { assertFalse(at(150.0, 0.0)) }
        assertFalse(at(170.0, 1.5))
    }

    @Test
    fun `a car creeping out of the car park is followed within three positions`() {
        assertFalse(at(5.0, 0.0))
        assertTrue(at(35.0, 3.0))
        assertTrue(at(38.0, 3.0))
        assertFalse(at(41.0, 3.0))
        repeat(20) { assertFalse(at(60.0, 0.5)) }
    }

    @Test
    fun `the driver comes back on foot and drives off without ending the charge`() {
        at(0.0, 0.0)
        assertTrue(at(300.0, 1.2))
        assertFalse(at(5.0, 0.8))
        assertFalse(at(12.0, 4.5))
        assertFalse(at(90.0, 12.0))
    }

    @Test
    fun `restarted while the car drives - the phone wins at once`() {
        assertFalse(at(500.0, 13.0))
        assertFalse(at(510.0, 0.0))
    }

    @Test
    fun `restarted at a red light - the phone wins as soon as the car moves`() {
        assertTrue(at(500.0, 0.0))
        assertFalse(at(505.0, 4.5))
        assertFalse(at(700.0, 0.0))
    }

    @Test
    fun `too far to have walked`() = assertFalse(at(1_100.0, 0.0))

    @Test
    fun `one glitch of the receiver indoors changes nothing`() {
        at(0.0, 0.0)
        assertTrue(at(200.0, 3.0))
        assertTrue(at(200.0, 0.2))
        assertTrue(at(200.0, 3.0))
        val burst = LevelWatch.Fix(seconds * 1000 + 100, 48.0 + 200 / 111_195.0, 2.0, 3.0)
        repeat(5) { assertTrue("same second", car.staysAt(spot, burst)) }
    }

    @Test
    fun `the charger is known from the first position until the car leaves`() {
        val departure = ChargeDeparture(0L)
        assertNull(departure.spot())
        departure.onFix(LevelWatch.Fix(1_000, 48.0, 2.0, 0.0), 40.0)
        departure.onFix(LevelWatch.Fix(60_000, 48.002, 2.0, 1.3), 40.0)
        assertEquals(spot, departure.spot())
        // Kept through a restart.
        assertEquals(spot, ChargeDeparture.decode(departure.encode(), 0L).spot())
        (1..3).forEach { departure.onFix(LevelWatch.Fix(60_000 + it * 1000L, 48.003, 2.0, 12.0), 40.0) }
        assertNull(departure.spot())
    }

    @Test
    fun `a resumed route starts from the charger and not from the restaurant`() {
        val charger = ResumeOrigin.Fix(48.0, 2.0, 0L)
        val restaurant = ResumeOrigin.Start(48.003, 2.0, isPosition = true)
        val near = ResumeOrigin.NEAR_CHARGER_KM
        assertEquals(ResumeOrigin.Step.REBUILD, ResumeOrigin.step(charger, restaurant, true, false, near))
        assertEquals(ResumeOrigin.Step.READY, ResumeOrigin.step(charger, restaurant, true, false))
        val there = ResumeOrigin.Start(48.0, 2.0, isPosition = true)
        assertEquals(ResumeOrigin.Step.READY, ResumeOrigin.step(charger, there, true, false, near))
    }
}
