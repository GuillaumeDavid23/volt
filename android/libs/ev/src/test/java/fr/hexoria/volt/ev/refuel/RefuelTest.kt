package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.fuel.BrandConfidence
import fr.hexoria.volt.ev.garage.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefuelTest {
    private val diesel = setOf(FuelType.DIESEL)
    private val onRoad = FuelStop("road", "Aire", 20.0, 0.2, 30.0, diesel, mapOf(FuelType.DIESEL to PumpPrice(1.95, 0)))
    private val cheap =
        FuelStop("cheap", "Super", 15.0, 3.0, 300.0, diesel, mapOf(FuelType.DIESEL to PumpPrice(1.65, 0)))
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
        // 40 l x 0.30 less 0.17 l of detour: the 270 s are said beside, not hidden in the euros.
        assertEquals(11.75, best.netSavingEur!!, 0.02)
        assertEquals(270.0, best.extraS, 0.0)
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
        val zero = cheap.copy(prices = mapOf(FuelType.DIESEL to PumpPrice(0.0, 0)))
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, zero), request)!!.stop.id)
        val noReference = RefuelAdvisor.choose(listOf(onRoad.copy(prices = emptyMap()), cheap), request)!!
        assertEquals("road", noReference.stop.id)
        assertNull(noReference.price)
        assertNull(noReference.netSavingEur)
    }

    @Test
    fun `a known price is preferred to a blind stop as easy`() {
        val blind = onRoad.copy(id = "blind", detourS = 20.0, prices = emptyMap())
        assertEquals("road", RefuelAdvisor.choose(listOf(blind, onRoad), request)!!.stop.id)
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
            RefuelAdvisor.accepted(request.copy(fuel = f, need = need, prefs = RefuelPrefs(acceptsE10 = e10)))
        assertNull(RefuelAdvisor.choose(listOf(onRoad), request.copy(fuel = FuelType.SP95_E10)))
        assertTrue(FuelType.SP95 in fuels(FuelType.SP95_E10))
        assertTrue(FuelType.SP95_E10 !in fuels(FuelType.SP95))
        assertTrue(FuelType.SP95_E10 in fuels(FuelType.SP95, e10 = true))
        assertEquals(listOf(FuelType.E85), fuels(FuelType.E85))
        assertTrue(FuelType.SP95_E10 in fuels(FuelType.E85, FuelNeed.BREAKDOWN))
        assertEquals(listOf(FuelType.DIESEL), fuels(FuelType.DIESEL, FuelNeed.BREAKDOWN))
        assertEquals("no risk makes it suitable", listOf(FuelType.SP98), fuels(FuelType.SP98, FuelNeed.BREAKDOWN))
        assertFalse(FuelType.SP95_E10 in fuels(FuelType.LPG, FuelNeed.BREAKDOWN))
        assertTrue(FuelType.SP95 in fuels(FuelType.LPG, FuelNeed.BREAKDOWN))
    }

    @Test
    fun `a low tank near home is no alarm and a good station is asked in time`() {
        val home = RefuelWatch()
        assertEquals(RefuelWatch.Verdict.PROPOSE, home.update(FuelNow(0, 5.0, 35.0, 0.0), 3.0))
        assertEquals(FuelNeed.COMFORT, home.need)
        val far = FuelNow(0, 400.0, 260.0, 210.0)
        assertEquals(RefuelWatch.Verdict.SEARCH, RefuelWatch().update(far, 250.0, chosenKm = 60.0))
        assertEquals(RefuelWatch.Verdict.PROPOSE, RefuelWatch().update(far, 250.0, chosenKm = 12.0))
    }

    @Test
    fun `three rankings of the same stations`() {
        val far = cheap.copy(id = "far", detourKm = 12.0, detourS = 1500.0, prices = price(1.60))
        val stops = listOf(far, cheap, onRoad)
        fun ids(by: RefuelRank) = RefuelAdvisor.rank(stops, request, by).map { it.stop.id }
        assertEquals(listOf("cheap", "far", "road"), ids(RefuelRank.RECOMMENDED))
        assertEquals("far", ids(RefuelRank.CHEAPEST).first())
        assertEquals("road", ids(RefuelRank.FASTEST).first())
    }

    @Test
    fun `a few cents never make a detour`() {
        val cents = cheap.copy(prices = price(1.93))
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, cents), request)!!.stop.id)
        // Listed as the cheapest, it says what it really saves.
        val listed = RefuelAdvisor.rank(listOf(onRoad, cents), request, RefuelRank.CHEAPEST)
        assertTrue(listed.all { it.netSavingEur!! < 1.0 })
    }

    @Test
    fun `an older price must save more`() {
        // About 1.4 EUR better once the time is paid.
        val fresh = cheap.copy(prices = price(1.853))
        val older = cheap.copy(prices = mapOf(FuelType.DIESEL to PumpPrice(1.853, 0, fresh = false)))
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, fresh), request)!!.stop.id)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, older), request)!!.stop.id)
    }

    @Test
    fun `a toll nobody can price must be covered by a larger saving`() {
        val fresh = cheap.copy(prices = price(1.853))
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, fresh), request)!!.stop.id)
        val exit = fresh.copy(tollUnknown = true)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, exit), request)!!.stop.id)
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, cheap.copy(tollUnknown = true)), request)!!.stop.id)
    }

    @Test
    fun `a preferred brand never imposes a long detour`() {
        val liked = request.copy(prefs = RefuelPrefs(preferredBrands = setOf("Super")))
        val far = cheap.copy(prices = price(1.94), brand = "Super", detourKm = 10.0, detourS = 900.0)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, far), liked)!!.stop.id)
    }

    @Test
    fun `supermarkets are preferred when sure and near enough`() {
        val same = cheap.copy(prices = price(1.90), brand = "Super", detourS = 120.0, supermarket = true)
        val few = request.copy(liters = 20.0)
        fun choose(s: FuelStop, on: Boolean) =
            RefuelAdvisor.choose(listOf(onRoad, s), few.copy(prefs = RefuelPrefs(supermarkets = on)))!!.stop.id
        assertEquals("road", choose(same, false))
        assertEquals("cheap", choose(same, true))
        assertEquals("road", choose(same.copy(supermarket = null), true))
        assertEquals("a doubtful brand is no reason", "road", choose(same.copy(brandTrust = BrandConfidence.LOW), true))
        assertEquals("no long detour for it", "road", choose(same.copy(detourKm = 10.0, detourS = 900.0), true))
    }

    @Test
    fun `a closed station is never proposed and unknown hours are not closed`() {
        val closed = cheap.copy(open = false)
        assertEquals(listOf("road"), RefuelAdvisor.rank(listOf(onRoad, closed), request).map { it.stop.id })
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, cheap.copy(open = null)), request)!!.stop.id)
    }

    @Test
    fun `preferences hold until they leave nothing or the tank runs dry`() {
        fun choose(p: RefuelPrefs, need: FuelNeed = FuelNeed.COMFORT) = RefuelAdvisor.choose(
            listOf(onRoad, cheap.copy(brand = "Super")),
            request.copy(need = need, prefs = p),
        )!!.stop.id
        assertEquals("road", choose(RefuelPrefs(avoidedBrands = setOf("super"))))
        assertEquals("road", choose(RefuelPrefs(maxDetourMin = 3.0)))
        val onlyAvoided = listOf(cheap.copy(brand = "Super"))
        val prefs = RefuelPrefs(avoidedBrands = setOf("Super"))
        assertEquals("cheap", RefuelAdvisor.choose(onlyAvoided, request.copy(prefs = prefs))!!.stop.id)
        val same = cheap.copy(prices = price(1.90), brand = "Super", detourS = 120.0)
        val liked = request.copy(prefs = RefuelPrefs(preferredBrands = setOf("Super")))
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, same), request.copy(liters = 20.0))!!.stop.id)
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, same), liked.copy(liters = 20.0))!!.stop.id)
    }

    @Test
    fun `the volume is what the driver puts in and what the tank takes`() {
        assertEquals(38.0, RefuelAdvisor.litersToAdd(50.0, 12.0, null), 0.0)
        assertEquals(20.0, RefuelAdvisor.litersToAdd(50.0, 12.0, 20.0), 0.0)
        assertEquals(38.0, RefuelAdvisor.litersToAdd(50.0, 12.0, 60.0), 0.0)
        assertEquals(RefuelAdvisor.DEFAULT_LITERS, RefuelAdvisor.litersToAdd(null, null, null), 0.0)
        assertEquals("a full tank takes nothing", 0.0, RefuelAdvisor.litersToAdd(50.0, 50.0, null), 0.0)
        assertEquals("nor more than its size", 25.0, RefuelAdvisor.litersToAdd(25.0, null, null), 0.0)
    }

    @Test
    fun `the litres are those missing at each pump`() {
        val full = request.copy(rangeKm = 900.0, tank = RefuelAdvisor.TankNow(50.0, 50.0))
        val near = onRoad.copy(kmAhead = 100.0, detourKm = 0.0)
        val far = cheap.copy(kmAhead = 500.0, detourKm = 0.0)
        val byId = RefuelAdvisor.rank(listOf(near, far), full).associateBy { it.stop.id }
        assertEquals(5.5, byId.getValue("road").liters, 0.001)
        assertEquals(27.5, byId.getValue("cheap").liters, 0.001)
        assertEquals(27.5 * 0.30, byId.getValue("cheap").netSavingEur!!, 0.001)
        // More litres further on are not a dearer stop.
        assertEquals("cheap", RefuelAdvisor.rank(listOf(near, far), full, RefuelRank.CHEAPEST).first().stop.id)
    }

    @Test
    fun `a probable brand weighs less than a sure one and a doubtful one is not avoided`() {
        val few = request.copy(liters = 20.0, prefs = RefuelPrefs(preferredBrands = setOf("Super")))
        val same = cheap.copy(prices = price(1.90), brand = "Super", detourS = 120.0)
        assertEquals("cheap", RefuelAdvisor.choose(listOf(onRoad, same), few)!!.stop.id)
        val probable = same.copy(brandTrust = BrandConfidence.MEDIUM)
        assertEquals("road", RefuelAdvisor.choose(listOf(onRoad, probable), few)!!.stop.id)
        val avoid = request.copy(prefs = RefuelPrefs(avoidedBrands = setOf("Super")))
        fun ids(trust: BrandConfidence?) =
            RefuelAdvisor.rank(listOf(onRoad, same.copy(brandTrust = trust)), avoid).map { it.stop.id }
        assertEquals(listOf("road"), ids(BrandConfidence.MEDIUM))
        assertTrue("cheap" in ids(BrandConfidence.LOW))
    }

    @Test
    fun `without a list of stations a risk of running dry is still said and nothing else`() {
        val risk = FuelProposal.withoutStations(FuelNeed.BREAKDOWN, 12.0)!!
        assertTrue("not « no station on the route »", risk.noList)
        assertEquals(null, risk.choice)
        assertEquals(12.0, risk.rangeKm, 0.0)
        FuelNeed.entries.filter { it != FuelNeed.BREAKDOWN }.forEach {
            assertEquals("$it", null, FuelProposal.withoutStations(it, 60.0))
        }
    }

    private fun price(eur: Double) = mapOf(FuelType.DIESEL to PumpPrice(eur, 0))

    @Test
    fun `a station already named stays while it can be used`() {
        val both = listOf(onRoad, cheap)
        assertEquals("cheap", RefuelAdvisor.choose(both, request, null)!!.stop.id)
        assertEquals("road", RefuelAdvisor.choose(both, request, "road")!!.stop.id)
        assertEquals("passed", "cheap", RefuelAdvisor.choose(listOf(cheap), request, "road")!!.stop.id)
        assertEquals(
            "closed",
            "cheap",
            RefuelAdvisor.choose(listOf(onRoad.copy(open = false), cheap), request, "road")!!.stop.id,
        )
        val urgent = request.copy(need = FuelNeed.BREAKDOWN)
        assertEquals("near empty", "road", RefuelAdvisor.choose(both, urgent, "cheap")!!.stop.id)
    }
}
