package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.garage.TollClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TollPricerTest {
    /** Stations A, B, C… every 0.1° of longitude on one parallel, a gate on each. */
    private fun pricer(kinds: String, closed: Map<String, Int> = emptyMap(), open: Map<String, Int> = emptyMap()) =
        TollPricer(
            TollGrid(
                kinds.mapIndexed { i, k ->
                    val kind = when (k) {
                        'B' -> TollStation.Kind.BARRIER
                        'L' -> TollStation.Kind.LOOSE_RAMP
                        else -> TollStation.Kind.RAMP
                    }
                    TollStation(('A' + i).toString(), "A1", kind)
                },
                kinds.indices.map { TollGrid.Gate(47.0, it / 10.0, it, 10.0) },
                listOf(
                    TollGrid.Table(
                        "grid",
                        0,
                        closed.entries.associate { (k, v) -> TollGrid.key(k[0] - 'A', k[1] - 'A') to prices(v) },
                        open.entries.associate { (k, v) -> k[0] - 'A' to prices(v) },
                    ),
                ),
                emptyList(),
                emptyList(),
            ),
        )

    private fun prices(cents: Int) = intArrayOf(cents, -1, 0, cents, cents)

    /** From just before the first station to just after the last one. */
    private fun drive(p: TollPricer, stations: Int, c: TollClass = TollClass.CLASS_1): TollEstimate {
        val route = (0..stations).map { RoutePoint(47.0, it / 10.0 - 0.05, it * 7_600.0, it * 240.0) }
        return p.estimate(route, true, c, 1) { null }
    }

    private fun priced(e: TollEstimate) = (e as TollEstimate.Priced).eur

    @Test
    fun aPublishedThroughPriceWinsOverItsParts() {
        val p = pricer("RBR", closed = mapOf("AB" to 300, "BC" to 400, "AC" to 650))
        assertEquals(6.5, priced(drive(p, 3)), 0.0)
    }

    @Test
    fun aBarrierCanEndAStretchAndStartTheNext() {
        val p = pricer("RBR", closed = mapOf("AB" to 300, "BC" to 400))
        assertEquals(7.0, priced(drive(p, 3)), 0.0)
        // A ramp cannot: the car left the motorway there.
        assertTrue(drive(pricer("RRR", closed = mapOf("AB" to 300, "BC" to 400)), 3) is TollEstimate.Unknown)
        assertTrue(drive(pricer("RRR", closed = mapOf("AC" to 650)), 3) is TollEstimate.Unknown)
    }

    @Test
    fun comingBackByTheSameRampStartsAnotherStretch() {
        // A, then B, 3 km off the motorway and back to B, then C.
        val lons = listOf(-0.05, 0.05, 0.1, 0.14, 0.1, 0.15, 0.25)
        fun there(p: TollPricer): TollEstimate {
            var m = 0.0
            val route = lons.mapIndexed { i, lon ->
                m += if (i == 0) 0.0 else kotlin.math.abs(lon - lons[i - 1]) * 76_000
                RoutePoint(47.0, lon, m, m / 30)
            }
            return p.estimate(route, true, TollClass.CLASS_1, 1) { null }
        }
        assertEquals(7.0, priced(there(pricer("RRR", closed = mapOf("AB" to 300, "BC" to 400, "AC" to 650)))), 0.0)
        assertTrue(there(pricer("RRR", closed = mapOf("AB" to 300))) !is TollEstimate.Priced)
        // Paid each time through at an open station, never once for two.
        assertEquals(1.8, priced(there(pricer("RRR", open = mapOf("A" to 40, "B" to 50, "C" to 40)))), 1e-9)
    }

    @Test
    fun aRampOnlyPassedByDoesNotBreakTheStretch() {
        assertEquals(6.5, priced(drive(pricer("RLR", closed = mapOf("AC" to 650)), 3)), 0.0)
    }

    @Test
    fun openAndClosedTollsAddUpOnce() {
        val p = pricer("BRR", closed = mapOf("BC" to 400), open = mapOf("A" to 250))
        assertEquals(6.5, priced(drive(p, 3)), 0.0)
        // Included in the through price: not counted twice.
        val through = pricer("BRR", closed = mapOf("BC" to 400, "AB" to 100), open = mapOf("A" to 250, "B" to 90))
        assertEquals(6.5, priced(drive(through, 3)), 0.0)
    }

    @Test
    fun twoReadingsWithTwoPricesAreNotGuessed() {
        val p = pricer("RBBR", closed = mapOf("AB" to 300, "BD" to 400, "AC" to 500, "CD" to 100))
        assertTrue(drive(p, 4) is TollEstimate.Unknown)
    }

    @Test
    fun anEntryWithoutItsExitAndAMissingClassStayUnknown() {
        val p = pricer("RR", closed = mapOf("AB" to 300))
        assertTrue(drive(p, 1) is TollEstimate.Unknown)
        assertEquals(3.0, priced(drive(p, 2)), 0.0)
        assertTrue(drive(p, 2, TollClass.CLASS_2) is TollEstimate.Unknown)
        assertTrue("0 is no price", drive(p, 2, TollClass.CLASS_3) is TollEstimate.Unknown)
    }

    @Test
    fun movingHolidaysAreFound() {
        // Easter Monday, Ascension and Whit Monday of 2026 and 2027.
        for ((y, m, d) in listOf("2026-4-6", "2026-5-14", "2026-5-25", "2027-3-29", "2027-5-6", "2027-5-17").map {
            it.split('-').map(String::toInt)
        }) {
            assertTrue("$y-$m-$d", FrenchHolidays.isHoliday(y, m, d))
        }
        assertFalse(FrenchHolidays.isHoliday(2026, 4, 7))
        assertFalse(FrenchHolidays.isHoliday(2026, 12, 28))
        assertTrue(FrenchHolidays.isHoliday(2026, 12, 25))
    }
}
