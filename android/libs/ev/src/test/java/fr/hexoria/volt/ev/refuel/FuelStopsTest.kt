package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.fuel.BrandConfidence
import fr.hexoria.volt.ev.fuel.BrandSource
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrice
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesInfo
import fr.hexoria.volt.ev.fuel.FuelRupture
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.fuel.StationBrand
import fr.hexoria.volt.ev.garage.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up stations along a made-up straight road at 80 km/h. */
class FuelStopsTest {
    private val now = 1_000_000_000L
    private val day = 86_400L

    private fun station(id: String, lat: Double, ageDays: Int, hours: String? = null, out: Boolean = false) =
        FuelStation(
            id, lat, 0.01, 100, false, false,
            mapOf(FuelCode.B7 to FuelPrice(1.7, now - ageDays * day)),
            if (out) mapOf(FuelCode.B7 to FuelRupture(true, null)) else emptyMap(),
            hours, emptySet(), "00000", "Ville $id",
        )

    private val prices = FuelPrices(
        FuelPricesInfo("FR", "EUR", "1", now, now, "source"),
        listOf(
            station("near", 45.1, 0),
            station("week", 45.2, 5),
            station("old", 45.3, 20),
            station("ancient", 45.4, 60),
            station("dry", 45.5, 0, out = true),
            station("shut", 45.6, 0, hours = "Mo-Su 08:00-09:00"),
        ),
    )

    private val corridor = RouteCorridor.fromFlat(
        (0..100).flatMap { i ->
            val m = i * 1113.2
            listOf(45.0 + i / 100.0, 0.0, m, m / 22.2, Double.NaN)
        }.toDoubleArray(),
    )!!

    private val request = RefuelAdvisor.Request(FuelType.DIESEL, FuelNeed.COMFORT, 500.0, 40.0, 5.5, 120.0)

    private fun stops(drivenKm: Double = 0.0) =
        FuelStops.of(FuelStops.along(corridor, prices, request), prices, drivenKm, now) { km ->
            LocalTime(1, 600).plusSeconds(km * 45)
        }.associateBy { it.id }

    @Test
    fun `each price keeps its own age`() {
        val s = stops()
        assertTrue(s.getValue("near").prices.getValue(FuelType.DIESEL).fresh)
        assertFalse(s.getValue("week").prices.getValue(FuelType.DIESEL).fresh)
        assertTrue(s.getValue("old").prices.isEmpty())
        assertEquals(now - 20 * day, s.getValue("old").oldPrices.getValue(FuelType.DIESEL).atS)
        assertTrue(s.getValue("ancient").run { prices.isEmpty() && oldPrices.isEmpty() })
    }

    @Test
    fun `out of fuel and closed stations are not proposed`() {
        val s = stops()
        assertFalse(FuelType.DIESEL in s.getValue("dry").sold)
        assertEquals(false, s.getValue("shut").open)
        assertNull(s.getValue("near").open)
        val ids = RefuelAdvisor.rank(s.values.toList(), request).map { it.stop.id }
        assertEquals(setOf("near", "week", "old", "ancient"), ids.toSet())
    }

    @Test
    fun `distances are counted from the car`() {
        val s = stops(drivenKm = 15.0)
        assertFalse("near" in s)
        assertEquals(22.3 - 15, s.getValue("week").kmAhead, 1.5)
    }

    @Test
    fun `leaving a tolled motorway is said and a free one is not suspected`() {
        fun corridorAt(mps: Double) = RouteCorridor.fromFlat(
            (0..100).flatMap { i -> listOf(45.0 + i / 100.0, 0.0, i * 1113.2, i * 1113.2 / mps, Double.NaN) }
                .toDoubleArray(),
        )!!
        fun suspected(road: RouteCorridor, tolledKm: Double?, from: FuelPrices = prices) = FuelStops.of(
            FuelStops.along(road, from, request),
            from,
            0.0,
            now,
            FuelStops.TollCheck(road, tolledKm),
        ) { LocalTime(1, 600) }.any { it.tollUnknown }
        val motorway = corridorAt(33.0)
        assertTrue(suspected(motorway, 80.0))
        assertTrue("an unknown toll is not a free road", suspected(motorway, null))
        assertFalse(suspected(motorway, 0.0))
        assertFalse(suspected(corridorAt(22.0), 80.0))
        val area = FuelPrices(prices.info, prices.stations.map { it.copy(motorway = true) })
        assertFalse(suspected(motorway, 80.0, area))
    }

    @Test
    fun `brands are sure from medium and a card pump is told apart`() {
        fun one(confidence: BrandConfidence?, pump: Boolean = false): FuelStop {
            val brand = confidence?.let { StationBrand("Super", it, BrandSource.OSM_TAGS, true) }
            val shut = station("a", 45.2, 0, hours = "Mo-Su 08:00-09:00")
            val file = FuelPrices(prices.info, listOf(shut.copy(stationBrand = brand, payAtPump24h = pump)))
            return FuelStops.of(FuelStops.along(corridor, file, request), file, 0.0, now) { LocalTime(1, 600) }.single()
        }
        assertFalse(one(BrandConfidence.LOW).brandSure)
        assertTrue(one(BrandConfidence.MEDIUM).run { brandSure && supermarket == true })
        assertFalse(one(null).brandSure)
        assertEquals(false, one(null).open)
        assertEquals(listOf(480 to 540), one(null).hours)
        assertNull(stops().getValue("near").hours)
        assertTrue(one(null, pump = true).run { cardPump24h && open == true })
    }
}
