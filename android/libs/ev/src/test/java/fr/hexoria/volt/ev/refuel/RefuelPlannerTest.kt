package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.refuel.RefuelPlanner.Coverage
import org.junit.Assert.assertEquals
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
        assertTrue(p.stops.isEmpty() && p.coverage == Coverage.COMPLETE)
    }

    @Test
    fun `the cheap station is taken before the reserve forces a dear one`() {
        val p = plan(400.0, 750.0)
        assertEquals(listOf("180.0"), p.stops.map { it.choice.stop.id })
        assertEquals(Coverage.COMPLETE, p.coverage)
        assertTrue("${p.stops.first().choice.netSavingEur}", p.stops.first().choice.netSavingEur!! > 10)
    }

    @Test
    fun `not so early that one more stop is needed`() {
        // From 180 km, a 450 km tank does not reach the end with the reserve: a later station does.
        val p = plan(400.0, 700.0, full = 450.0)
        assertEquals(1, p.stops.size)
        assertTrue(p.stops.first().choice.stop.kmAhead >= 300)
        assertEquals(Coverage.COMPLETE, p.coverage)
    }

    @Test
    fun `several stops on a very long trip`() {
        val long = (1..60).map { station(it * 40.0, 1.90) }
        val p = plan(300.0, 2000.0, full = 800.0, stops = long)
        assertEquals(Coverage.COMPLETE, p.coverage)
        assertEquals(3, p.stops.size)
        assertEquals(p.stops.map { it.choice.stop.kmAhead }.sorted(), p.stops.map { it.choice.stop.kmAhead })
        val legs = listOf(300.0) + p.stops.map { 800.0 }
        val at = listOf(0.0) + p.stops.map { it.choice.stop.kmAhead } + 2000.0
        at.zipWithNext().zip(legs).forEach { (leg, range) -> assertTrue("$leg", leg.second - leg.first <= range) }
    }

    @Test
    fun `an unknown tank plans the first stop only and a desert is said`() {
        val unknown = plan(300.0, 2000.0, full = null)
        assertEquals(1, unknown.stops.size)
        assertEquals("never said to be enough", Coverage.UNKNOWN, unknown.coverage)
        val none = plan(300.0, 600.0, stops = listOf(station(500.0, 1.8)))
        assertTrue(none.stops.isEmpty())
        assertEquals(Coverage.INCOMPLETE, none.coverage)
    }

    @Test
    fun `the way back from the pump is taken off the full tank`() {
        // 500 km full, 6 km there and back: 497 km left on the route.
        val aside = listOf(station(100.0, 1.80).copy(detourKm = 6.0))
        fun coverage(rest: Double) = plan(200.0, 100.0 + rest - 50.0, full = 500.0, stops = aside).coverage
        assertEquals(Coverage.COMPLETE, coverage(497.0))
        assertEquals(Coverage.INCOMPLETE, coverage(499.0))
    }

    @Test
    fun `a partial fill pays both branches of the detour`() {
        val aside = listOf(station(100.0, 1.80).copy(detourKm = 6.0))
        val r = request.copy(rangeKm = 200.0, liters = 11.2, prefs = RefuelPrefs(liters = 11.2))

        // 200 km less 100 less 6, and 11.2 l at 5.6 l/100 km: 294 km left on the route.
        fun coverage(rest: Double) =
            RefuelPlanner.plan(aside, r, 100.0 + rest - 50.0, RefuelPlanner.Tank(500.0, 50.0)).coverage
        assertEquals(Coverage.COMPLETE, coverage(293.0))
        assertEquals(Coverage.INCOMPLETE, coverage(295.0))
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
    fun `the hours of the day are written as the file gives them`() {
        val h = "Mo-Fr 14:00-19:30,06:00-12:00; Sa 08:00-12:00; Su off"
        fun hours(day: Int, hour: Int, text: String = h) = OpeningHours.dayRanges(text, LocalTime(day, hour * 60))
        assertEquals("06:00-12:00, 14:00-19:30", OpeningHours.text(hours(1, 13)!!))
        assertEquals("08:00-12:00", OpeningHours.text(hours(6, 9)!!))
        assertEquals("closed all day is known", emptyList<Pair<Int, Int>>(), hours(7, 9))
        assertNull(OpeningHours.text(hours(7, 9)!!))
        assertTrue(OpeningHours.isAllDay(hours(7, 3, "24/7")!!))
        assertTrue(OpeningHours.isAllDay(hours(7, 3, "Mo-Su 00:00-24:00")!!))
        assertEquals("yesterday's night", "18:00-02:00", OpeningHours.text(hours(6, 1, "Fr 18:00-02:00")!!))
        assertNull("another day only", hours(2, 10, "Fr 18:00-20:00"))
        assertNull("an unread rule", hours(2, 10, "Mo-Su 08:00-20:00; PH off"))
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

    /** A plug-in hybrid starts on its battery: its range says more kilometres than its tank holds. */
    @Test
    fun `the litres of the first stop are counted from the tank`() {
        val r = request.copy(rangeKm = 200.0, tank = RefuelAdvisor.TankNow(40.0, 5.6))
        val near = listOf(station(10.0, 1.80, 0.0))
        val stop = RefuelPlanner.plan(near, r, 300.0, RefuelPlanner.Tank(700.0, 50.0)).stops.first()
        assertEquals(40.0 - 5.6 + 0.56, stop.choice.liters, 0.01)
    }
}
