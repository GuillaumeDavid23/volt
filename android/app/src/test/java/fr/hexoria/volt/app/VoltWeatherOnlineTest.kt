package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.io.File
import org.junit.After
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

    private companion object {
        const val WAIT_MS = 5_000L
        const val STEP_MS = 20L
    }
}
