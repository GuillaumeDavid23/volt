package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.energy.EnergyFixtures.boufflersHesdin
import fr.hexoria.volt.ev.energy.EnergyFixtures.straight
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherTest {
    /** Real MET Norway compact answer for Hesdin (50.37, 2.04) fetched on 17/12/2026, trimmed. CC BY 4.0. */
    private val sample = checkNotNull(javaClass.classLoader?.getResource("energy/metno_compact_sample.json")).readText()
    private val fetched = Instant.parse("2026-12-17T17:30:00Z").toEpochMilli()

    @Test
    fun parsesTheCapturedCompactForecast() {
        val hours = MetNoForecast.parse(sample, fetched)
        assertEquals(16, hours.size)
        val first = hours.first()
        assertEquals(Instant.parse("2026-12-17T18:00:00Z").toEpochMilli(), first.timeMs)
        assertEquals(50.37, first.lat, 1e-9)
        assertEquals(2.04, first.lon, 1e-9)
        assertEquals(5.8, first.tempC, 1e-9)
        assertEquals(3.9, first.windSpeedMps, 1e-9)
        assertEquals(152.5, first.windFromDeg, 1e-9)
        assertEquals(0.0, first.precipitationMmH, 1e-9)
        assertFalse(first.snow)
        // The later 6-hourly steps have no next hour: their 6 h amount is spread over the hours.
        assertTrue(hours.all { it.precipitationMmH >= 0 && it.fetchedMs == fetched })
    }

    @Test
    fun anUnreadableAnswerGivesNothing() {
        assertTrue(MetNoForecast.parse("<html>403</html>", 0L).isEmpty())
        assertTrue(MetNoForecast.parse("{\"type\":\"Feature\"}", 0L).isEmpty())
    }

    @Test
    fun theRequestRoundsCoordinatesAndNamesTheAttribution() {
        assertEquals(
            "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=50.37&lon=2.04",
            MetNoForecast.url(50.3715, 2.0375),
        )
        assertTrue(MetNoForecast.ATTRIBUTION.contains("MET Norway"))
    }

    @Test
    fun theCacheSurvivesARoundTripAndDropsOldHours() {
        val hours = MetNoForecast.parse(sample, fetched)
        val cell = WeatherCell.of(50.37, 2.04)
        val cache = WeatherCache().apply { put(cell, hours) }
        val back = WeatherCache.parse(cache.serialize(fetched))
        assertEquals(hours.size, back.hours(cell).size)
        assertEquals(hours.first().tempC, back.hours(cell).first().tempC, 1e-9)
        assertFalse(back.needsFetch(cell, fetched + 3_600_000))
        assertTrue(back.needsFetch(cell, fetched + 3 * 3_600_000))
        assertTrue(back.needsFetch(WeatherCell.of(48.0, 2.0), fetched))
        // Ten days later every hour is past: nothing is written.
        assertEquals("", cache.serialize(fetched + 10 * 86_400_000L + 7 * 3_600_000))
        assertTrue(WeatherCache.parse("garbage;line\n1;2;x;4;5;6;7;8").all().isEmpty())
    }

    @Test
    fun theFieldGivesTheHourOfPassageNearTheRoute() {
        val hours = MetNoForecast.parse(sample, fetched)
        val field = WeatherField(hours, fetched)
        val at19 = Instant.parse("2026-12-17T19:10:00Z").toEpochMilli()
        val (point, source) = field.at(50.30, 2.02, at19)!!
        assertEquals(Instant.parse("2026-12-17T19:00:00Z").toEpochMilli(), point.timeMs)
        assertEquals(WeatherSource.FORECAST, source)
        assertNull(field.at(45.6, -1.0, at19)) // Royan: too far from any forecast
        assertEquals(
            WeatherSource.CACHED_FORECAST,
            WeatherField(hours, fetched + 5 * 3_600_000).at(50.3, 2.0, at19)!!.second,
        )
    }

    @Test
    fun aFewSamplesAlongTheRouteNeverOnePerSegment() {
        val short = RouteWeatherPlan.samples(boufflersHesdin().segments, 0L)
        assertTrue(short.size in 1..2)
        val long = straight(700, 110.0)
        val samples = RouteWeatherPlan.samples(long.segments, 0L)
        assertTrue("${samples.size}", samples.size in 14..16)
        assertTrue(samples.zipWithNext().all { (a, b) -> b.passMs > a.passMs })
    }

    @Test
    fun theSeasonalDefaultIsColdInDecemberAndColderAtNight() {
        val noon = Instant.parse("2026-12-17T12:00:00Z").toEpochMilli()
        val evening = Instant.parse("2026-12-17T19:00:00Z").toEpochMilli()
        val july = Instant.parse("2026-07-17T12:00:00Z").toEpochMilli()
        assertEquals(4.5, SeasonalDefaults.tempC(noon), 1e-9)
        assertEquals(1.5, SeasonalDefaults.tempC(evening), 1e-9)
        assertEquals(18.0, SeasonalDefaults.tempC(july), 1e-9)
    }

    @Test
    fun withoutForecastTheEnvironmentSaysItUsesADefault() {
        val segment = boufflersHesdin().segments.first()
        val (c, source) = EnergyEnvironment(departureMs = 0L).resolve(segment, fr.hexoria.volt.ev.TripConditions())
        assertEquals(WeatherSource.SEASONAL_DEFAULT, source)
        assertTrue(c.outsideTempC < 5)
        val measured = EnergyEnvironment(measuredOutsideC = 7.0).resolve(segment, fr.hexoria.volt.ev.TripConditions())
        assertEquals(WeatherSource.MEASURED to 7.0, measured.second to measured.first.outsideTempC)
    }

    @Test
    fun headingFollowsTheCompass() {
        assertEquals(0.0, headingDeg(48.0, 2.0, 48.1, 2.0), 1e-6)
        assertEquals(90.0, headingDeg(48.0, 2.0, 48.0, 2.1), 1e-6)
        assertEquals(180.0, headingDeg(48.1, 2.0, 48.0, 2.0), 1e-6)
        assertTrue(headingDeg(48.0, 2.0, 48.0, 2.0).isNaN())
    }
}
