package fr.hexoria.volt.ev.range

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FuelMeterTest {
    private var now = 0L

    /** One km at 60 km/h with the flow read every 2 s. */
    private fun FuelMeter.km(rate: Double, model: Double, readings: Int = 30): FuelSample? {
        repeat(readings) {
            now += 2_000
            onRate(rate, now)
        }
        now += (30 - readings) * 2_000L
        return drove(1.0, 1.0 / 60, model)
    }

    @Test
    fun aSwingingFloatDoesNotMoveTheLevel() {
        val m = FuelMeter(50.0, learns = true)
        assertNull(m.onLevel(60.0))
        assertNull(m.onLevel(60.0))
        assertEquals(30.0, m.onLevel(60.0)!!, 1e-9)
        assertEquals(30.0, m.onLevel(72.0)!!, 1e-9)
        assertEquals(30.0, m.onLevel(48.0)!!, 1e-9)
    }

    @Test
    fun withoutTheTankSizeThereAreNoLitres() {
        val m = FuelMeter(null, learns = true)
        repeat(5) { assertNull(m.onLevel(60.0)) }
    }

    @Test
    fun theFlowGivesTheRealConsumption() {
        val m = FuelMeter(50.0, learns = true)
        // 3.6 L/h at 60 km/h is 6 L/100 km; the model said 5.
        val sample = (1..40).firstNotNullOf { m.km(3.6, 0.05) }
        assertEquals(1.2, sample.ratio, 0.01)
        assertEquals(25.0, sample.km, 1e-9)
    }

    @Test
    fun aStretchTheFlowDidNotFollowIsLeftOut() {
        val m = FuelMeter(50.0, learns = true)
        repeat(10) { assertNull(m.km(3.6, 0.05)) }
        assertNull(m.km(3.6, 0.05, readings = 10))
        val sample = (1..40).firstNotNullOf { m.km(3.6, 0.05) }
        assertEquals(1.2, sample.ratio, 0.01)
    }

    @Test
    fun aLargeDropOfTheTankTeachesWhenThereIsNoFlow() {
        val m = FuelMeter(50.0, learns = true)
        var percent = 80.0
        var sample: FuelSample? = null
        var km = 0
        while (sample == null && km < 400) {
            percent -= 0.12 // 6 L/100 km in a 50 L tank
            m.onLevel(percent)
            sample = m.drove(1.0, 1.0 / 60, 0.05)
            km++
        }
        assertEquals(1.2, sample!!.ratio, 0.05)
    }

    @Test
    fun aRefuelStartsAgain() {
        val m = FuelMeter(50.0, learns = true)
        repeat(7) { m.onLevel(80.0) }
        repeat(100) { m.drove(1.0, 1.0 / 60, 0.05) }
        repeat(7) { m.onLevel(60.0) }
        repeat(7) { m.onLevel(75.0) }
        repeat(7) { m.onLevel(54.0) }
        // 26 points under the first level, but the car was filled in between.
        assertNull(m.drove(1.0, 1.0 / 60, 0.05))
        repeat(7) { m.onLevel(49.0) }
        assertNotNull(m.drove(1.0, 1.0 / 60, 0.05))
    }

    @Test
    fun aLostLinkForgetsWhatWasUnderWay() {
        val m = FuelMeter(50.0, learns = true)
        repeat(20) { m.km(3.6, 0.05) }
        m.interrupt()
        repeat(20) { assertNull(m.km(3.6, 0.05)) }
        assertNull(m.onLevel(40.0))
    }

    @Test
    fun aPlugInHybridTeachesNothing() {
        val m = FuelMeter(40.0, learns = false)
        repeat(60) { assertNull(m.km(0.0, 0.05)) }
    }
}
