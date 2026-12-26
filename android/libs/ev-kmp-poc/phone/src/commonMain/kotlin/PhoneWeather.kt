package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.MetNoForecast
import fr.hexoria.volt.ev.energy.RouteWeatherPlan
import fr.hexoria.volt.ev.energy.WeatherCache
import fr.hexoria.volt.ev.energy.WeatherCell
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.range.WindowWeather
import java.io.File

/** Forecasts of MET Norway along the route, as VoltWeather of Android: about 10 km around, never the exact place. */
internal class PhoneWeather(private val file: File, private val clock: () -> Long) {
    private var cache = if (file.isFile) WeatherCache.parse(file.readText()) else WeatherCache()
    private var online = true
    private val asked = HashMap<String, WeatherCell>()
    private var place: Pair<Double, Double>? = null

    fun at(latitude: Double, longitude: Double) {
        place = latitude to longitude
    }

    fun missing(segments: List<RouteSegment>): List<String> {
        if (!online) return emptyList()
        val now = clock()
        return RouteWeatherPlan.samples(segments, now).take(MAX_FETCHES).map { it.cell }
            .filter { cache.needsFetch(it, now) }
            .map { cell -> MetNoForecast.url(cell.lat, cell.lon).also { asked[it] = cell } }
    }

    fun received(address: String, json: String) {
        val cell = asked.remove(address)?.takeIf { online } ?: return
        val hours = MetNoForecast.parse(json, clock()).ifEmpty { return }
        cache.put(cell, hours)
        file.writeText(cache.serialize(clock()))
        publish()
    }

    fun turn(on: Boolean) {
        online = on
        if (!on) {
            cache = WeatherCache()
            file.delete()
        }
        publish()
    }

    fun publish() = VoltVehicle.setWeather(WeatherField(cache.all(), clock()).takeUnless { it.isEmpty })

    /** Where the car is, for what it learns there. */
    fun here(): WindowWeather? {
        val (latitude, longitude) = place ?: return null
        val now = clock()
        val (point, _) = WeatherField(cache.all(), now).at(latitude, longitude, now) ?: return null
        return WindowWeather(point.tempC, point.precipitationMmH > 0)
    }

    private companion object {
        const val MAX_FETCHES = 20
    }
}
