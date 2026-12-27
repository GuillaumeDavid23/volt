package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.range.ConsumptionBasis
import fr.hexoria.volt.ev.range.RangeEstimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Car temperature against forecasts (docs/volt/ENERGY_MODEL.md §4). SYNTHETIC readings and forecast. */
class OutsideTemperatureTest {
    private val now = 1_765_990_800_000L
    private val lat = 50.3
    private val lon = 2.0

    private fun reading(temp: Double, ageMs: Long = 0L, origin: DataOrigin = DataOrigin.MEASURED) =
        OutsideReading(temp, now - ageMs, origin)

    @Test
    fun reliableMeansReadOnTheCarRecentAndPlausible() {
        assertTrue(OutsideTemperature.reliable(reading(3.0), now))
        assertTrue(OutsideTemperature.reliable(reading(3.0, OutsideTemperature.MAX_AGE_MS), now))
        assertFalse(OutsideTemperature.reliable(reading(3.0, OutsideTemperature.MAX_AGE_MS + 1), now))
        assertFalse(OutsideTemperature.reliable(reading(3.0, -60_000L), now)) // dated in the future
        assertFalse(OutsideTemperature.reliable(reading(-40.0), now)) // sensor fault value
        assertFalse(OutsideTemperature.reliable(reading(80.0), now))
        assertFalse(OutsideTemperature.reliable(reading(Double.NaN), now))
        assertFalse(OutsideTemperature.reliable(reading(3.0, origin = DataOrigin.SIMULATED), now))
        assertFalse(OutsideTemperature.reliable(reading(3.0, origin = DataOrigin.MANUAL), now))
        assertFalse(OutsideTemperature.reliable(reading(3.0, origin = DataOrigin.ESTIMATED), now))
    }

    private fun forecast(temp: Double) = WeatherField(
        listOf(0, 1, 2, 3).map {
            WeatherPoint(lat, lon, now + it * 3_600_000L, temp, 0.0, 0.0, 0.0, now)
        },
        now,
    )

    private fun env(measured: Double?, atMs: Long = now) = EnergyEnvironment(
        weather = forecast(10.0),
        measuredOutsideC = measured,
        measuredOutsideAtMs = atMs,
        departureMs = now,
    )

    private fun segmentAt(startS: Double) = RouteSegment(1.0, 80.0, startS = startS, lat = lat, lon = lon)

    @Test
    fun theCarWinsNearItTheForecastFurtherOn() {
        val e = env(3.0)
        val near = e.resolve(segmentAt(10 * 60.0), TripConditions())
        assertEquals(3.0 to WeatherSource.MEASURED, near.first.outsideTempC to near.second)
        val far = e.resolve(segmentAt(90 * 60.0), TripConditions())
        assertEquals(10.0 to WeatherSource.FORECAST, far.first.outsideTempC to far.second)
        // No car reading: the forecast everywhere.
        val none = env(null).resolve(segmentAt(0.0), TripConditions())
        assertEquals(WeatherSource.FORECAST, none.second)
    }

    /** Online weather turned off (privacy audit P4): no forecast at all, the car's reading first, then the season. */
    @Test
    fun withOnlineWeatherOffTheCarThenTheSeason() {
        val withCar = EnergyEnvironment(measuredOutsideC = 3.0, measuredOutsideAtMs = now, departureMs = now)
        assertEquals(WeatherSource.MEASURED, withCar.resolve(segmentAt(0.0), TripConditions()).second)
        val withoutCar = EnergyEnvironment(departureMs = now)
        val seasonal = withoutCar.resolve(segmentAt(0.0), TripConditions())
        assertEquals(WeatherSource.SEASONAL_DEFAULT, seasonal.second)
        assertEquals(SeasonalDefaults.tempC(now, lon), seasonal.first.outsideTempC, 0.0)
    }

    @Test
    fun aReadingOfTodaySaysNothingOfADepartureTomorrow() {
        val later = now + 24 * 3_600_000L
        val e = EnergyEnvironment(measuredOutsideC = 3.0, measuredOutsideAtMs = now, departureMs = later)
        assertEquals(WeatherSource.SEASONAL_DEFAULT, e.resolve(segmentAt(0.0), TripConditions()).second)
    }

    @Test
    fun withoutAForecastTheReadingIsCarriedAndSaidSo() {
        val e = EnergyEnvironment(measuredOutsideC = 3.0, measuredOutsideAtMs = now, departureMs = now)
        val far = e.resolve(segmentAt(2 * 3600.0), TripConditions())
        assertEquals(3.0, far.first.outsideTempC, 0.0)
        assertEquals(WeatherSource.MEASURED_EXTRAPOLATED, far.second)
        assertTrue(
            EnergyUncertainty.share(ParamOrigin.PUBLISHED, WeatherSource.MEASURED_EXTRAPOLATED, true, 0.0) >
                EnergyUncertainty.share(ParamOrigin.PUBLISHED, WeatherSource.MEASURED, true, 0.0),
        )
    }

    private fun battery(temp: Double, ageMs: Long, origin: DataOrigin = DataOrigin.MEASURED) = BatteryState(
        50.0,
        now - ageMs,
        origin,
        outsideTempC = temp,
        source = TelemetrySource.OBD2,
        trust = DataTrust.VALIDATED_ON_VEHICLE,
    )

    @Test
    fun anOldOrSimulatedReadingIsNotAKnownTemperature() {
        assertEquals(3.0, OutsideTemperature.of(battery(3.0, 0L), now)!!.tempC, 0.0)
        assertNull(OutsideTemperature.of(battery(3.0, OutsideTemperature.MAX_AGE_MS + 1), now))
        assertNull(OutsideTemperature.of(battery(3.0, 0L, DataOrigin.SIMULATED), now))
        val model = EnergyConsumptionEstimator(fr.hexoria.volt.ev.VehicleProfile.PEUGEOT_E208_2020)
        val fresh = RangeEstimator.estimate(battery(3.0, 0L), 46.3, model, false, now)!!
        assertEquals(ConsumptionBasis.MODEL_AT_TEMPERATURE, fresh.consumptionBasis)
        val old = RangeEstimator.estimate(battery(3.0, 20 * 60_000L), 46.3, model, false, now)!!
        assertEquals(ConsumptionBasis.MODEL_ONLY, old.consumptionBasis)
    }
}
