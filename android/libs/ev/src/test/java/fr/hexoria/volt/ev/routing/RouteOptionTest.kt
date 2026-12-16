package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VehicleProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteOptionTest {
    private val profile = VehicleProfile.PEUGEOT_E208_2020
    private val estimator = EnergyConsumptionEstimator(profile)
    private val flat90 = listOf(RouteSegment(lengthKm = 100.0, speedKmh = 90.0))

    @Test
    fun profileNamesMatchTheEngine() {
        // Values read by libs/routing/volt_weighting.cpp.
        val names = NavigationProfile.entries.map { it.settingsValue }
        assertEquals(listOf("intelligent", "economic", "fast", "comfort"), names)
        assertEquals(NavigationProfile.COMFORT, NavigationProfile.fromSettings("comfort"))
        assertEquals(NavigationProfile.FAST, NavigationProfile.fromSettings(null))
        assertEquals(NavigationProfile.FAST, NavigationProfile.fromSettings("waze"))
        assertFalse(NavigationProfile.FAST in NavigationProfile.EXPERIMENTAL)
    }

    @Test
    fun energyAndArrivalFromTheVehicleModel() {
        val option = RouteOption.of(
            RouteReason.BEST_WITHOUT_TOLL, 3600.0, 100_000.0, TollInfo.None, TrafficInfo.NoData,
            flat90, estimator, profile.usableCapacityKwh, socPercent = 80.0, simulated = false,
        )
        assertEquals(16.0, option.energyKwh!!, 1e-6)
        assertEquals(160.0, option.whPerKm!!, 1e-6)
        val arrival = option.arrival as ArrivalEstimate.Ok
        assertEquals(80.0 - 16.0 / profile.usableCapacityKwh * 100, arrival.socPercent, 1e-6)
    }

    @Test
    fun unknownBatteryGivesNoArrival() {
        val option = RouteOption.of(
            RouteReason.BEST_WITHOUT_TOLL, 3600.0, 100_000.0, TollInfo.Unknown, TrafficInfo.NoData,
            flat90, estimator, profile.usableCapacityKwh, socPercent = null, simulated = false,
        )
        assertNull(option.arrival)
        assertTrue(option.energyKwh!! > 0)
    }

    @Test
    fun noProfileNoEnergy() {
        val option = RouteOption.of(
            RouteReason.BEST_WITHOUT_TOLL, 3600.0, 100_000.0, TollInfo.None, TrafficInfo.NoData,
            emptyList(), estimator, profile.usableCapacityKwh, socPercent = 80.0, simulated = false,
        )
        assertNull(option.energyKwh)
        assertNull(option.whPerKm)
        assertNull(option.arrival)
    }

    @Test
    fun missingTrafficIsNotFreeFlow() {
        val free = TrafficInfo.Observed(delayS = 0.0, ageS = 60, coverage = 1.0)
        assertNotEquals(TrafficInfo.NoData, free)
        // A tolled route without known price keeps the price unknown, not zero.
        assertNull(TollInfo.Tolled(12.0).priceEur)
    }

    @Test
    fun simulatedBatteryStaysFlagged() {
        val option = RouteOption.of(
            RouteReason.TOLL_FASTER, 3000.0, 100_000.0, TollInfo.Tolled(80.0), TrafficInfo.NoData,
            flat90, estimator, profile.usableCapacityKwh, socPercent = 20.0, simulated = true,
        )
        assertTrue(option.arrival!!.simulated)
        assertTrue(option.arrival is ArrivalEstimate.Insufficient)
    }
}
