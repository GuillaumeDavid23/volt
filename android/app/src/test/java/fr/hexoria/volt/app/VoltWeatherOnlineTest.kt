package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Privacy audit P4: online weather is optional, and turning it off deletes the forecasts kept on the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltWeatherOnlineTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val cacheFile get() = File(app.filesDir, "volt_weather_cache.txt")

    @After
    fun reset() = PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }

    @Test
    fun onByDefault() {
        assertTrue(VoltWeather.isOnline(app))
    }

    @Test
    fun turningItOffDeletesTheKeptForecasts() {
        cacheFile.writeText("")
        PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean(VoltWeather.KEY_ONLINE, false) }
        assertFalse(VoltWeather.isOnline(app))

        VoltWeather.onOnlineChanged(app, false)

        val deadline = System.currentTimeMillis() + WAIT_MS
        while (cacheFile.exists() && System.currentTimeMillis() < deadline) Thread.sleep(STEP_MS)
        assertFalse(cacheFile.exists())
    }

    @Test
    fun noForecastIsRequestedWhenItIsOff() {
        val calls = AtomicInteger()
        val real = VoltWeather.download
        VoltWeather.download = { _, _ ->
            calls.incrementAndGet()
            emptyList()
        }
        try {
            PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean(VoltWeather.KEY_ONLINE, false) }
            VoltWeather.refresh(app, amiensToParis())
            VoltWeather.awaitIdle()
            assertEquals(0, calls.get())

            // Same trip with the setting on: the test does see requests, so the zero above means something.
            PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean(VoltWeather.KEY_ONLINE, true) }
            VoltWeather.refresh(app, amiensToParis())
            VoltWeather.awaitIdle()
            assertTrue(calls.get() > 0)
        } finally {
            VoltWeather.download = real
        }
    }

    private fun amiensToParis() = RouteCorridor(
        (0..120).map { i ->
            RoutePoint(49.894 - i * 0.0087, 2.296 + i * 0.0005, distM = i * 1_000.0, timeS = i * 40.0)
        },
    )

    private companion object {
        const val WAIT_MS = 5_000L
        const val STEP_MS = 20L
    }
}
