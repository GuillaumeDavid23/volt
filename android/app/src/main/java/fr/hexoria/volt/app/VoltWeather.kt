package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.MetNoForecast
import fr.hexoria.volt.ev.energy.RouteWeatherPlan
import fr.hexoria.volt.ev.energy.WeatherCache
import fr.hexoria.volt.ev.energy.WeatherCell
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.energy.WeatherSource
import fr.hexoria.volt.ev.range.WindowWeather
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Weather for the energy model (docs/volt/ENERGY_MODEL.md §4): MET Norway Locationforecast 2.0 compact for a few
 * cells of the route (one every ~50 km, [RouteWeatherPlan]), asked for the centre of a 0.1° cell (about 10 km) so the
 * exact route is never sent, cached on disk by cell and hour and reused across recalculations and trips. Navigation
 * never waits for it: without network the cache, then the seasonal default, are used and the report says so.
 * Parsing and interpolation live in libs/ev; only the HTTP call is here.
 *
 * Optional (privacy audit P4, [KEY_ONLINE], on by default): turned off, nothing is asked and the forecasts kept on
 * the phone are deleted; the model then uses the car's outside temperature when OBD2 reads it reliably, else the
 * seasonal default ([fr.hexoria.volt.ev.energy.EnergyEnvironment.resolve]), and [sourceNote] tells the driver which.
 */
object VoltWeather {
    private const val TAG = "VoltWeather"
    private const val FILE_NAME = "volt_weather_cache.txt"
    private const val TIMEOUT_MS = 8_000

    /** Never more than this many downloads for one route (Rural start → Royan needs 15). */
    private const val MAX_FETCHES = 20

    /** MET Norway asks for an identifying User-Agent; no personal data in it. */
    private val userAgent = "VoltNav/${BuildConfig.VERSION_NAME} github.com/GuillaumeDavid23/volt"

    private val worker = Executors.newSingleThreadExecutor()

    /** The only network call of this object; replaced by tests to prove that nothing leaves when it is off. */
    @VisibleForTesting
    internal var download: (WeatherCell, Long) -> List<WeatherPoint> = ::fetchMetNo

    /** Waits for the pending refreshes (tests). */
    @VisibleForTesting
    internal fun awaitIdle() {
        worker.submit {}.get()
    }

    @Volatile
    private var cache: WeatherCache? = null

    @Volatile
    private var appContext: Context? = null

    /** Setting « Météo en ligne » (Settings > Privacy), on by default. */
    const val KEY_ONLINE = "volt_weather_online"

    @JvmStatic
    fun isOnline(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ONLINE, true)

    /** Loads the cache and gives the model what it already knows; cheap, no network. */
    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        worker.execute { if (isOnline(app)) publish(load(app)) else forget(app) }
    }

    /** The setting changed: turned off, the forecasts kept on the phone are deleted and no longer used. */
    @JvmStatic
    fun onOnlineChanged(context: Context, online: Boolean) {
        val app = context.applicationContext
        worker.execute { if (online) publish(load(app)) else forget(app) }
    }

    private fun forget(app: Context) {
        cache = WeatherCache()
        File(app.filesDir, FILE_NAME).delete()
        VoltVehicle.setWeather(null)
    }

    /**
     * Where the weather of the estimate for [corridor] comes from, worded for the trip sheet (« Météo : prévisions
     * MET Norway »…), with a mention when online weather is off; null without a physics estimate.
     */
    @JvmStatic
    fun sourceNote(context: Context, corridor: RouteCorridor?): String? {
        val route = corridor ?: return null
        val main = VoltVehicle.energyReport(route.segments, route.hasAltitudes)?.prediction?.mainWeather ?: return null
        val source = context.getString(
            when (main) {
                WeatherSource.FORECAST -> R.string.volt_weather_source_forecast
                WeatherSource.CACHED_FORECAST -> R.string.volt_weather_source_cached
                WeatherSource.MEASURED -> R.string.volt_weather_source_car
                WeatherSource.MEASURED_EXTRAPOLATED -> R.string.volt_weather_source_car_extrapolated
                WeatherSource.SEASONAL_DEFAULT -> R.string.volt_weather_source_seasonal
            },
        )
        return if (isOnline(context)) source else context.getString(R.string.volt_weather_source_offline, source)
    }

    /**
     * Fetches the cells of [corridor] that are missing or older than 2 h, then updates the model. [onNew] is told, on
     * the worker, only when a forecast came.
     */
    @JvmStatic
    @JvmOverloads
    fun refresh(context: Context, corridor: RouteCorridor, onNew: () -> Unit = {}) {
        val app = context.applicationContext
        appContext = app
        if (!isOnline(app)) return
        val samples = RouteWeatherPlan.samples(corridor.segments, VoltDeparture.atMs())
        worker.execute {
            val store = load(app)
            val now = System.currentTimeMillis()
            var fetched = 0
            for (sample in samples.take(MAX_FETCHES)) {
                if (!isOnline(app)) return@execute // turned off meanwhile
                if (!store.needsFetch(sample.cell, now)) continue
                runCatching { store.put(sample.cell, download(sample.cell, now)) }
                    .onSuccess { fetched++ }
                    .onFailure { Log.i(TAG, "No forecast for a route cell: ${it.message}") }
            }
            if (fetched > 0) runCatching { File(app.filesDir, FILE_NAME).writeText(store.serialize(now)) }
            publish(store)
            if (fetched > 0) onNew()
        }
    }

    /**
     * Weather where the car is now, for the learning bands; null without a forecast near it. Reads the last known
     * position only, never asks for one.
     */
    @JvmStatic
    fun windowWeather(): WindowWeather? {
        val context = appContext ?: return null
        val location = MwmApplication.from(context).locationHelper.savedLocation ?: return null
        val field = cache?.let { WeatherField(it.all(), System.currentTimeMillis()) } ?: return null
        val (point, _) = field.at(location.latitude, location.longitude, System.currentTimeMillis()) ?: return null
        return WindowWeather(point.tempC, point.precipitationMmH > 0)
    }

    private fun publish(store: WeatherCache) {
        val field = WeatherField(store.all(), System.currentTimeMillis())
        VoltVehicle.setWeather(field.takeUnless { it.isEmpty })
    }

    private fun load(context: Context): WeatherCache {
        cache?.let { return it }
        val file = File(context.filesDir, FILE_NAME)
        val loaded = runCatching { if (file.isFile) WeatherCache.parse(file.readText()) else WeatherCache() }
            .getOrDefault(WeatherCache())
        cache = loaded
        return loaded
    }

    private fun fetchMetNo(cell: WeatherCell, nowMs: Long): List<WeatherPoint> = run {
        val connection = URL(MetNoForecast.url(cell.lat, cell.lon)).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", userAgent)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val hours = MetNoForecast.parse(connection.inputStream.bufferedReader().use { it.readText() }, nowMs)
            if (hours.isEmpty()) throw IOException("Unreadable forecast")
            hours
        } finally {
            connection.disconnect()
        }
    }
}
