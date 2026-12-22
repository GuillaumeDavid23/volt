package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.garage.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefuelPlannerTest {
    private val diesel = setOf(FuelType.DIESEL)

    private fun station(km: Double, eur: Double, detourS: Double = 60.0) =
        FuelStop("$km", null, km, detourS / 100, detourS, diesel, mapOf(FuelType.DIESEL to PumpPrice(eur, 0)))

    /** A motorway: a dear station every 40 km, one cheap town station at 180 km. */
    private val road = (1..19).map { station(it * 40.0, 2.10) } + station(180.0, 1.70, 300.0)

    private fun plan(range: Double, trip: Double, full: Double? = 800.0, stops: List<FuelStop> = road) =
        RefuelPlanner.plan(stops, request.copy(rangeKm = range), trip, RefuelPlanner.Tank(full, 50.0))

    private val request = RefuelAdvisor.Request(FuelType.DIESEL, FuelNeed.COMFORT, 300.0, 45.0, 5.6, 120.0)

    @Test
    fun `no stop when the tank lasts`() {
        val p = plan(700.0, 600.0)
        assertTrue(p.stops.isEmpty() && p.complete)
    }

    @Test
    fun `the cheap station is taken before the reserve forces a dear one`() {
        val p = plan(400.0, 750.0)
        assertEquals(listOf("180.0"), p.stops.map { it.choice.stop.id })
        assertTrue(p.complete)
        assertTrue("${p.stops.first().choice.netSavingEur}", p.stops.first().choice.netSavingEur!! > 10)
    }

    @Test
    fun `not so early that one more stop is needed`() {
        // From 180 km, a 450 km tank does not reach the end with the reserve: a later station does.
        val p = plan(400.0, 700.0, full = 450.0)
        assertEquals(1, p.stops.size)
        assertTrue(p.stops.first().choice.stop.kmAhead >= 300)
        assertTrue(p.complete)
    }

    @Test
    fun `several stops on a very long trip`() {
        val long = (1..60).map { station(it * 40.0, 1.90) }
        val p = plan(300.0, 2000.0, full = 800.0, stops = long)
        assertTrue(p.complete)
        assertEquals(3, p.stops.size)
        assertEquals(p.stops.map { it.choice.stop.kmAhead }.sorted(), p.stops.map { it.choice.stop.kmAhead })
        val legs = listOf(300.0) + p.stops.map { 800.0 }
        val at = listOf(0.0) + p.stops.map { it.choice.stop.kmAhead } + 2000.0
        at.zipWithNext().zip(legs).forEach { (leg, range) -> assertTrue("$leg", leg.second - leg.first <= range) }
    }

    @Test
    fun `an unknown tank plans the first stop only and a desert is said`() {
        assertEquals(1, plan(300.0, 2000.0, full = null).stops.size)
        val none = plan(300.0, 600.0, stops = listOf(station(500.0, 1.8)))
        assertTrue(none.stops.isEmpty())
        assertFalse(none.complete)
    }

    @Test
    fun `the driver may pick another station of the same window`() {
        val p = plan(400.0, 750.0).stops.first()
        assertEquals("180.0", p.ranked(RefuelRank.CHEAPEST).first().stop.id)
        val fastest = p.ranked(RefuelRank.FASTEST).first().stop
        assertEquals(60.0, fastest.detourS, 0.0)
        val other = RefuelPlanner.plan(
            road,
            request.copy(rangeKm = 400.0),
            750.0,
            RefuelPlanner.Tank(800.0, 50.0),
            setOf(fastest.id),
        )
        assertEquals(listOf(fastest.id), other.stops.map { it.choice.stop.id })
    }

    @Test
    fun `opening hours of the price file`() {
        val h = "Mo-Fr 06:00-12:00,14:00-19:30; Sa 08:00-12:00; Su off"
        fun open(day: Int, hour: Int, min: Int = 0, text: String = h) =
            OpeningHours.isOpen(text, LocalTime(day, hour * 60 + min))
        assertEquals(true, open(1, 6))
        assertEquals(false, open(3, 13))
        assertEquals(true, open(5, 19, 29))
        assertEquals(false, open(6, 14))
        assertEquals(false, open(7, 10))
        assertEquals(true, open(7, 3, text = "24/7"))
        assertEquals(true, open(6, 1, text = "Fr 18:00-02:00"))
        assertNull(open(2, 10, text = "Fr 18:00-20:00"))
        assertNull("unread is not closed", open(2, 10, text = "PH off"))
        assertEquals(LocalTime(1, 30), LocalTime(7, 23 * 60).plusSeconds(5400.0))
    }
}
