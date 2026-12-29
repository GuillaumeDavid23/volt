package fr.hexoria.volt.ev.nearest

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargerDoubt
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.SlowChargers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargerChoiceTest {
    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val full = ChargerChoice.Car(e208, 80.0, KWH_KM)

    /** [km] north of the car, as the crow flies. */
    private fun station(
        id: String,
        km: Double,
        kw: Double = 100.0,
        connectors: Set<Connector> = setOf(Connector.CCS),
        availability: Availability = Availability.UNKNOWN,
    ) = ChargingStation(
        id = id,
        name = id,
        lat = LAT + km / KM_PER_DEGREE,
        lon = LON,
        maxPowerKw = kw,
        connectors = connectors,
        source = "test",
        availability = availability,
    )

    private fun ac(id: String, km: Double) = station(id, km, kw = 22.0, connectors = setOf(Connector.TYPE2))

    private fun around(car: ChargerChoice.Car?, vararg stations: ChargingStation) =
        ChargerChoice.around(GridStationIndex(stations.toList()), LAT, LON, car)

    private fun ChargerChoice.Candidates.ids() = stations.map { it.id }.toSet()

    @Test
    fun `a charger the car cannot plug into or that is out of service is left out`() {
        val found = around(
            full,
            station("chademo", 1.0, connectors = setOf(Connector.CHADEMO)),
            station("broken", 2.0, availability = Availability.OUT_OF_SERVICE),
            station("unknown plug", 2.5, connectors = emptySet()),
            station("good", 3.0),
        )
        assertEquals(setOf("good"), found.ids())
        assertEquals(true, found.withinReach)
    }

    @Test
    fun `hidden slow chargers leave the list and 22 kW stays`() {
        val stations = arrayOf(station("7", 1.0, kw = 7.4), ac("22", 2.0), station("fast", 9.0))
        assertEquals(setOf("7", "22", "fast"), around(full, *stations).ids())
        val found = around(full.copy(hideSlow = true), *stations)
        assertEquals(setOf("22", "fast"), found.ids())
        assertEquals(false, found.slowBack)
        val unknown = around(full.copy(percent = null, hideSlow = true), *stations)
        assertEquals("level not known", setOf("22", "fast"), unknown.ids())
    }

    @Test
    fun `hidden slow chargers come back when no faster one is within reach`() {
        val low = full.copy(percent = 12.0, hideSlow = true)
        val stations = arrayOf(station("7", 5.0, kw = 7.4), station("fast", 40.0))
        val found = around(low, *stations)
        assertEquals(setOf("7"), found.ids())
        assertTrue(found.slowBack)
        val index = GridStationIndex(stations.toList())
        assertTrue(ChargerChoice.needsSlow(index, LAT, LON, low))
        assertEquals(false, ChargerChoice.needsSlow(index, LAT, LON, low.copy(percent = 90.0)))
        assertEquals(false, ChargerChoice.needsSlow(index, LAT, LON, low.copy(percent = null)))
        val near = GridStationIndex(listOf(stations[0], station("fast", 6.0)))
        assertEquals(false, ChargerChoice.needsSlow(near, LAT, LON, low))
    }

    @Test
    fun `a charger of the map is slow only when all that is known there is`() {
        val index = GridStationIndex(listOf(station("7", 0.0, kw = 7.4), station("11", 1.0, kw = 11.0), ac("22", 1.02)))
        assertTrue(SlowChargers.isSlowPlace(index, LAT, LON))
        assertEquals(false, SlowChargers.isSlowPlace(index, LAT + 1.0 / KM_PER_DEGREE, LON))
        assertEquals("nothing known", false, SlowChargers.isSlowPlace(index, LAT + 5.0 / KM_PER_DEGREE, LON))
        assertEquals("power unknown", false, SlowChargers.isSlow(station("0", 0.0, kw = 0.0)))
    }

    @Test
    fun `the power is what the car takes`() {
        assertEquals(7.4, ChargerChoice.powerKw(ac("a", 1.0), e208), 1e-9)
        val mixed = station("m", 1.0, kw = 60.0, connectors = setOf(Connector.CHADEMO, Connector.TYPE2))
        assertEquals(7.4, ChargerChoice.powerKw(mixed, e208), 1e-9)
        assertEquals(e208.dcCurve.peakKw, ChargerChoice.powerKw(station("s", 1.0, kw = 300.0), e208), 1e-9)
    }

    @Test
    fun `with a low level only what can be reached is proposed`() {
        val low = full.copy(percent = 12.0)
        val found = around(low, station("near", 5.0), station("far", 40.0))
        assertEquals(setOf("near"), found.ids())
        assertEquals(true, found.withinReach)
    }

    @Test
    fun `when nothing is within reach the nearest are given and said so`() {
        val found = around(full.copy(percent = 4.0), ac("slow", 3.0), station("fast", 9.0))
        assertEquals(setOf("slow", "fast"), found.ids())
        assertEquals(false, found.withinReach)
    }

    @Test
    fun `without a level nothing is said of the reach`() {
        val car = full.copy(percent = null)
        val found = around(car, station("near", 5.0), station("far", 40.0))
        assertEquals(setOf("near", "far"), found.ids())
        assertNull(found.withinReach)
        assertNull(ChargerChoice.arrivalPercent(station("near", 5.0), LAT, LON, car))
    }

    @Test
    fun `the battery of a plug-in hybrid never limits the choice`() {
        val hybrid = full.copy(profile = e208.copy(plugInHybrid = true), percent = 1.0)
        val found = around(hybrid, station("near", 5.0))
        assertEquals(setOf("near"), found.ids())
        assertNull(found.withinReach)
    }

    @Test
    fun `without a vehicle any charger is a candidate`() {
        val found = around(null, station("chademo", 1.0, connectors = setOf(Connector.CHADEMO)), ac("ac", 2.0))
        assertEquals(setOf("chademo", "ac"), found.ids())
        assertNull(found.withinReach)
    }

    @Test
    fun `one charger per car park and the most powerful`() {
        assertEquals(setOf("fast"), around(full, ac("ac", 2.0), station("fast", 2.05)).ids())
    }

    @Test
    fun `slow points do not hide the fast ones`() {
        val fast = arrayOf(station("f1", 4.0), station("f2", 5.0), station("f3", 6.0))
        assertEquals(setOf("s1", "f1", "f2", "f3"), around(full, ac("s1", 1.0), ac("s2", 2.0), *fast).ids())
        assertEquals(setOf("f1", "f2", "f3"), around(full, ac("s", 3.5), *fast).ids())
        assertEquals(setOf("s1", "s2", "f1"), around(full, ac("s1", 1.0), ac("s2", 2.0), fast[0]).ids())
    }

    @Test
    fun `by distance a slow charger at 300 m stays with three fast ones further`() {
        val fast = arrayOf(station("f1", 1.5), station("f2", 2.0), station("f3", 2.5))
        val slow = ac("slow", 0.3)
        assertEquals(setOf("f1", "f2", "f3"), around(full, slow, *fast).ids())
        val nearest = ChargerChoice.around(GridStationIndex(listOf(slow, *fast)), LAT, LON, full, fastFirst = false)
        assertEquals(setOf("slow", "f1", "f2", "f3"), nearest.ids())
    }

    @Test
    fun `an implausible power is left out before any order`() {
        assertEquals(setOf("ok"), around(full, station("watts", 1.0, kw = 22000.0), station("ok", 2.0)).ids())
    }

    @Test
    fun `nothing around gives an empty list`() {
        assertTrue(around(full).stations.isEmpty())
        assertTrue(around(full, station("too far", 90.0)).stations.isEmpty())
    }

    private companion object {
        const val LAT = 50.0
        const val LON = 2.0
        const val KM_PER_DEGREE = 111.2
        const val KWH_KM = 0.17
    }

    @Test
    fun `a charger to confirm leaves the list when three confirmed ones are there`() {
        fun doubtful(id: String, km: Double, kw: Double = 100.0) =
            station(id, km, kw).copy(doubts = setOf(ChargerDoubt.ID_CUT_SHORT))
        val sure = listOf(station("a", 2.0), station("b", 3.0), station("c", 4.0))
        assertEquals(listOf("a", "b", "c"), ChargerChoice.confirmedFirst(sure + doubtful("d", 0.5), full).map { it.id })
        // Too few confirmed ones: it stays.
        assertEquals(3, ChargerChoice.confirmedFirst(sure.take(2) + doubtful("d", 0.5), full).size)
        // The only fast one within reach stays.
        val slow = listOf(ac("a", 2.0), ac("b", 3.0), ac("c", 4.0))
        assertEquals(
            listOf("a", "b", "c", "d"),
            ChargerChoice.confirmedFirst(slow + doubtful("d", 6.0), full).map { it.id },
        )
        val slowDoubt = doubtful("d", 6.0, kw = 7.0)
        assertEquals(listOf("a", "b", "c"), ChargerChoice.confirmedFirst(slow + slowDoubt, full).map { it.id })
    }
}
