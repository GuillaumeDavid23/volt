package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergyLabTripTest {
    private fun s(t: Long, km: Double, soc: Double?, pred: Double?, origin: DataOrigin = DataOrigin.MEASURED) =
        EnergyLabSample(t, km, null, soc, origin, pred, null, lat = 50.123456, lon = 2.123456)

    /** Boufflers → Hesdin, 17/12/2026: 37 % at the start, 34 % announced, about 30 % at arrival. */
    private fun boufflersHesdin(): EnergyLabTrip {
        val trip = EnergyLabTrip(0, routeKm = 20.0)
        trip.add(s(0, 0.0, 37.0, 34.0))
        trip.add(s(600_000, 10.0, 33.0, 31.0))
        trip.add(s(1_200_000, 20.0, 30.0, 30.0))
        trip.finish(1_200_000)
        return trip
    }

    @Test
    fun theRealTripErrorIsMeasured() {
        val trip = boufflersHesdin()
        assertEquals(34.0, trip.initialPrediction!!, 0.0)
        assertEquals(30.0, trip.latestPrediction!!, 0.0)
        assertEquals(7.0, trip.realDropPoints!!, 1e-9)
        assertEquals(3.0, trip.predictedDropPoints!!, 1e-9)
        assertEquals(-4.0, trip.arrivalErrorPoints!!, 1e-9)
        assertEquals(7.0 / 3.0, trip.dropRatio!!, 1e-9)
        assertEquals(4.0, trip.errorSoFarPoints!!, 1e-9) // optimistic by 4 points over the whole route
    }

    @Test
    fun midwayErrorUsesTheShareOfTheRoute() {
        val trip = EnergyLabTrip(0, routeKm = 20.0)
        trip.add(s(0, 0.0, 37.0, 34.0))
        trip.add(s(600_000, 10.0, 33.0, 31.0))
        assertEquals(1.5, trip.predictedDropSoFarPoints!!, 1e-9)
        assertEquals(2.5, trip.errorSoFarPoints!!, 1e-9)
        assertNull(trip.arrivalErrorPoints) // not arrived
    }

    @Test
    fun typedOrEstimatedLevelsAreNeverTheRealConsumption() {
        val trip = EnergyLabTrip(0, routeKm = 20.0)
        trip.add(s(0, 0.0, 37.0, 34.0, DataOrigin.MANUAL))
        trip.add(s(600_000, 10.0, 33.0, 31.0, DataOrigin.ESTIMATED))
        trip.add(s(900_000, 15.0, 32.0, 31.0, DataOrigin.SIMULATED))
        trip.finish(900_000)
        assertNull(trip.realDropPoints)
        assertNull(trip.arrivalErrorPoints)
    }

    @Test
    fun exportHasNoPositionUnlessAskedAndAPseudonym() {
        val trip = boufflersHesdin()
        val id = EnergyLabExport.pseudonym("garage-vehicle-1", "salt")
        assertEquals(12, id.length)
        assertEquals(id, EnergyLabExport.pseudonym("garage-vehicle-1", "salt"))
        assertFalse(id == EnergyLabExport.pseudonym("garage-vehicle-1", "other"))
        val meta = listOf("adapter SPP Android-Vlink 00:11:22:33:53:7F")
        val csv = EnergyLabExport.csv(trip, id, "test", meta, null, includePositions = false)
        assertFalse(csv.contains("50.12"))
        assertFalse(csv.contains("00:11:22"))
        assertTrue(csv.contains("# engine not available"))
        assertTrue(csv.contains("# arrival_error_points -4.0000"))
        assertTrue(csv.lines().any { it.startsWith(EnergyLabExport.HEADER) && !it.contains("lat") })
        val withGps = EnergyLabExport.csv(trip, id, "test", emptyList(), null, includePositions = true)
        assertTrue(withGps.contains("50.1235"))
    }
}
