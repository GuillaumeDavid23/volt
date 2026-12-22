package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.garage.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefuelTest {
    private val diesel = setOf(FuelType.DIESEL)
    private val onRoad = FuelStop("road", "Aire", 20.0, 0.2, 30.0, diesel, mapOf(FuelType.DIESEL to 1.95))
    private val cheap = FuelStop("cheap", "Super", 15.0, 3.0, 300.0, diesel, mapOf(FuelType.DIESEL to 1.65))
    private val request = RefuelAdvisor.Request(FuelType.DIESEL, FuelNeed.COMFORT, 90.0, 40.0, 5.5, 120.0)

    private fun now(range: Double, toReserve: Double? = range - 50, remaining: Double = 300.0) =
        FuelNow(0, remaining, range, toReserve)

    @Test
    fun `says nothing before the reserve is near`() {
        val w = RefuelWatch()
        assertEquals(RefuelWatch.Verdict.NOTHING, w.update(now(600.0, null), null))
        assertEquals(RefuelWatch.Verdict.SEARCH, w.update(now(200.0), 180.0))
        assertEquals(RefuelWatch.Verdict.PROPOSE, w.update(now(74.0), 60.0))
        assertEquals("no blinking", RefuelWatch.Verdict.PROPOSE, w.update(now(78.0), 60.0))
        assertEquals(FuelNeed.COMFORT, w.need)
    }

    @Test
    fun `a refusal holds until it is urgent`() {
        val w = RefuelWatch()
        w.update(now(70.0), 60.0)
        w.refused(70.0)
        assertEquals(RefuelWatch.Verdict.NOTHING, w.update(now(60.0), 50.0))
        assertEquals(RefuelWatch.Verdict.PROPOSE, w.update(now(39.0), 30.0))
        assertEquals(FuelNeed.BREAKDOWN, w.need)
        w.refused(39.0)
        assertEquals(RefuelWatch.Verdict.NOTHING, w.update(now(30.0), 20.0))
        assertEquals(RefuelWatch.Verdict.PROPOSE, w.update(now(19.0), 10.0))
    }

    @Test
    fun `the last station within reach is said at once`() {
        val w = RefuelWatch()
        assertEquals(RefuelWatch.Verdict.PROPOSE, w.update(now(120.0), 6.0))
        assertEquals(FuelNeed.BREAKDOWN, w.need)
    }

    @Test
    fun `a cheaper station wins only once its detour is paid`() {
        val best = RefuelAdvisor.choose(listOf(onRoad, cheap), request)!!
        assertEquals("cheap", best.stop.id)
        assertTrue("${best.savingEur}", best.savingEur!! in 9.0..10.0)
        val far = cheap.copy(detourKm = 12.0, detourS = 1500.0)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, far), request)!!.stop.id)
        val few = request.copy(liters = 5.0)
        assertEquals("a small fill is not worth it", "road", RefuelAdvisor.choose(listOf(onRoad, cheap), few)!!.stop.id)
    }

    @Test
    fun `an unknown price is neither free nor a bargain`() {
        val unknown = cheap.copy(prices = emptyMap())
        val best = RefuelAdvisor.choose(listOf(onRoad, unknown), request)!!
        assertEquals("road", best.stop.id)
        val zero = cheap.copy(prices = mapOf(FuelType.DIESEL to 0.0))
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, zero), request)!!.stop.id)
        val noReference = RefuelAdvisor.choose(listOf(onRoad.copy(prices = emptyMap()), cheap), request)!!
        assertEquals("road", noReference.stop.id)
        assertNull(noReference.eurPerLiter)
        assertNull(noReference.savingEur)
    }

    @Test
    fun `near empty the easiest station wins whatever its price`() {
        val urgent = request.copy(need = FuelNeed.BREAKDOWN, rangeKm = 35.0)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, cheap), urgent)!!.stop.id)
        assertNull("out of reach", RefuelAdvisor.choose(listOf(onRoad), urgent.copy(rangeKm = 15.0)))
    }

    @Test
    fun `only fuels the vehicle takes`() {
        fun fuels(f: FuelType, need: FuelNeed = FuelNeed.COMFORT, e10: Boolean = false) =
            RefuelAdvisor.accepted(request.copy(fuel = f, need = need, acceptsE10 = e10))
        assertNull(RefuelAdvisor.choose(listOf(onRoad), request.copy(fuel = FuelType.SP95_E10)))
        assertTrue(FuelType.SP95 in fuels(FuelType.SP95_E10))
        assertTrue(FuelType.SP95_E10 !in fuels(FuelType.SP95))
        assertTrue(FuelType.SP95_E10 in fuels(FuelType.SP95, e10 = true))
        assertEquals(listOf(FuelType.E85), fuels(FuelType.E85))
        assertTrue(FuelType.SP95_E10 in fuels(FuelType.E85, FuelNeed.BREAKDOWN))
        assertEquals(listOf(FuelType.DIESEL), fuels(FuelType.DIESEL, FuelNeed.BREAKDOWN))
    }
}
