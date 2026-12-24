package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrice
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesInfo
import fr.hexoria.volt.ev.fuel.FuelRupture
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.garage.FuelType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearestStopsTest {
    // Around Lyon: north of the car is +lat.
    private val lat = 45.75
    private val lon = 4.85
    private val north = Heading(0.0, 90.0)

    private fun charger(id: String, dLat: Double, dLon: Double = 0.0) =
        ChargingStation(id, id, lat + dLat, lon + dLon, 50.0, emptySet(), source = "test")

    private val behind1 = charger("behind1", -0.005)
    private val ahead3 = charger("ahead3", 0.03)
    private val ahead5 = charger("ahead5", 0.05)
    private val ahead8 = charger("ahead8", 0.08)

    @Test
    fun standingTheNearestFirst() {
        val got = NearestStops.chargers(listOf(ahead5, behind1, ahead8, ahead3), lat, lon, null)
        assertEquals(listOf("behind1", "ahead3", "ahead5"), got.map { it.stop.id })
        assertTrue(got.all { it.ahead == null })
    }

    @Test
    fun movingTheOnesInFrontFirst() {
        val got = NearestStops.chargers(listOf(ahead5, behind1, ahead8, ahead3), lat, lon, north)
        assertEquals(listOf("ahead3", "ahead5", "ahead8"), got.map { it.stop.id })
        assertTrue(got.all { it.ahead == true })
    }

    @Test
    fun oneBehindOnlyWhenTooFewInFront() {
        val got = NearestStops.chargers(listOf(behind1, ahead5), lat, lon, north)
        assertEquals(listOf("ahead5", "behind1"), got.map { it.stop.id })
        assertEquals(false, got[1].ahead)
    }

    @Test
    fun slowCarHasNoFront() {
        val got = NearestStops.chargers(listOf(ahead5, behind1), lat, lon, Heading(0.0, 5.0))
        assertEquals("behind1", got.first().stop.id)
        assertNull(got.first().ahead)
    }

    @Test
    fun theStationTheCarIsAtCountsAsInFront() {
        val here = charger("here", -0.0005)
        val got = NearestStops.chargers(listOf(ahead5, here), lat, lon, north)
        assertEquals(listOf("here", "ahead5"), got.map { it.stop.id })
    }

    @Test
    fun twoEntriesOfOnePlaceAreOneRow() {
        val twin = charger("twin", 0.03, 0.0001)
        val got = NearestStops.chargers(listOf(ahead3, twin, ahead5), lat, lon, null)
        assertEquals(listOf("ahead3", "ahead5"), got.map { it.stop.id })
    }

    @Test
    fun angleWrapsAroundNorth() {
        assertEquals(20.0, NearestStops.angleDeg(350.0, 10.0), 1e-9)
        assertEquals(180.0, NearestStops.angleDeg(0.0, 180.0), 1e-9)
    }

    @Test
    fun bearingEastIsNinety() {
        assertEquals(90.0, NearestStops.bearingDeg(0.0, 0.0, 0.0, 1.0), 1e-6)
    }

    private val now = 1_800_000_000L

    private fun station(id: String, dLat: Double, prices: Map<FuelCode, Double>, out: Set<FuelCode> = emptySet()) =
        FuelStation(
            "fr:$id", lat + dLat, lon, 100, false, false,
            prices.mapValues { FuelPrice(it.value, now) },
            out.associateWith { FuelRupture(true, null) },
            null, emptySet(), "69000", "Lyon",
        )

    private fun prices(vararg s: FuelStation) =
        FuelPrices(FuelPricesInfo("FR", "EUR", "1", now, now, "source"), s.toList())

    @Test
    fun dieselCarGetsDieselStationsOnly() {
        val p = prices(
            station("petrol", 0.01, mapOf(FuelCode.E10 to 1.8)),
            station("diesel", 0.02, mapOf(FuelCode.B7 to 1.7)),
        )
        val got = NearestStops.fuel(p, FuelType.DIESEL, lat, lon, null)
        assertEquals(listOf("fr:diesel"), got.map { it.stop.station.id })
        assertEquals(1.7, got[0].stop.price!!.perLitre, 1e-9)
    }

    @Test
    fun stationOutOfTheFuelIsLeftOut() {
        val p = prices(
            station("dry", 0.01, mapOf(FuelCode.B7 to 1.7), out = setOf(FuelCode.B7)),
            station("ok", 0.02, mapOf(FuelCode.B7 to 1.75)),
        )
        val got = NearestStops.fuel(p, FuelType.DIESEL, lat, lon, null)
        assertEquals(listOf("fr:ok"), got.map { it.stop.station.id })
    }

    @Test
    fun ownFuelPriceShownBeforeAnotherAccepted() {
        val p = prices(station("both", 0.01, mapOf(FuelCode.E5_98 to 1.95, FuelCode.E10 to 1.8)))
        val got = NearestStops.fuel(p, FuelType.SP95_E10, lat, lon, null)
        assertEquals(FuelCode.E10, got[0].stop.code)
    }

    @Test
    fun petrolCarTakesAnotherPetrolWhenItsOwnIsMissing() {
        val p = prices(station("sp98", 0.01, mapOf(FuelCode.E5_98 to 1.95)))
        val got = NearestStops.fuel(p, FuelType.SP95_E10, lat, lon, null)
        assertEquals(FuelCode.E5_98, got[0].stop.code)
    }
}
