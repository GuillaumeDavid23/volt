package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong

/** Where the weather behind a prediction comes from, best first. Shown in the energy report. */
enum class WeatherSource {
    /** Outside temperature read on the car (used for the place where the car is). */
    MEASURED,

    /**
     * The car's reading used beyond [OutsideTemperature.NEAR_MS] because no forecast covers the segment: an
     * assumption that the weather holds, never a measure there.
     */
    MEASURED_EXTRAPOLATED,

    /** MET Norway forecast fetched for this trip. */
    FORECAST,

    /** MET Norway forecast from the disk cache, older than [WeatherField.FRESH_MS]. */
    CACHED_FORECAST,

    /** No forecast: month and time-of-day climate default for northern France, never shown as a forecast. */
    SEASONAL_DEFAULT,
}

/**
 * Weather at one place and hour.
 *
 * @param fetchedMs when the forecast was downloaded (its age), or the reading time for a measure.
 */
data class WeatherPoint(
    val lat: Double,
    val lon: Double,
    val timeMs: Long,
    val tempC: Double,
    val windSpeedMps: Double,
    val windFromDeg: Double,
    val precipitationMmH: Double,
    val fetchedMs: Long,
) {
    /** Snow is likely on or falling on the road: precipitation near or below freezing. */
    val snow: Boolean get() = precipitationMmH >= PhysicsEnergyModel.WET_ROAD_MM_H && tempC <= SNOW_BELOW_C

    private companion object {
        const val SNOW_BELOW_C = 1.0
    }
}

/**
 * MET Norway Locationforecast 2.0 "compact" (api.met.no, data CC BY 4.0, "Data from MET Norway"). Only the fields the
 * energy model needs are read: air temperature, wind speed and direction, and the precipitation of the next hour (or
 * the next 6 hours divided by 6 for the later, 6-hourly steps).
 */
object MetNoForecast {
    const val ATTRIBUTION = "Weather data: MET Norway (CC BY 4.0)"

    /** Forecast hours of [json], or an empty list when it is not a readable compact forecast. */
    @JvmStatic
    fun parse(json: String, fetchedMs: Long): List<WeatherPoint> {
        val root = runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *> ?: return emptyList()
        val coords = ((root["geometry"] as? Map<*, *>)?.get("coordinates") as? List<*>) ?: return emptyList()
        val lon = coords.getOrNull(0) as? Double ?: return emptyList()
        val lat = coords.getOrNull(1) as? Double ?: return emptyList()
        val series = ((root["properties"] as? Map<*, *>)?.get("timeseries") as? List<*>).orEmpty()
        return series.mapNotNull { step -> (step as? Map<*, *>)?.let { point(it, lat, lon, fetchedMs) } }
    }

    private fun point(step: Map<*, *>, lat: Double, lon: Double, fetchedMs: Long): WeatherPoint? {
        val time = (step["time"] as? String)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: return null
        val data = step["data"] as? Map<*, *> ?: return null
        val details = ((data["instant"] as? Map<*, *>)?.get("details") as? Map<*, *>) ?: return null
        val temp = details["air_temperature"] as? Double ?: return null
        val precipitation = precipitation(data, "next_1_hours", 1.0) ?: precipitation(data, "next_6_hours", SIX)
        return WeatherPoint(
            lat = lat,
            lon = lon,
            timeMs = time,
            tempC = temp,
            windSpeedMps = details["wind_speed"] as? Double ?: 0.0,
            windFromDeg = details["wind_from_direction"] as? Double ?: Double.NaN,
            precipitationMmH = precipitation ?: 0.0,
            fetchedMs = fetchedMs,
        )
    }

    private fun precipitation(data: Map<*, *>, key: String, hours: Double): Double? {
        val details = ((data[key] as? Map<*, *>)?.get("details") as? Map<*, *>) ?: return null
        return (details["precipitation_amount"] as? Double)?.div(hours)
    }

    /** Request URL for one cell; coordinates rounded to 2 decimals as MET Norway asks (cache friendly). */
    @JvmStatic
    fun url(lat: Double, lon: Double): String = String.format(
        Locale.ROOT,
        "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.2f&lon=%.2f",
        lat,
        lon,
    )

    private const val SIX = 6.0
}

/** A grid cell of [WeatherCache.CELL_DEG] degrees: forecasts are fetched and kept per cell. */
data class WeatherCell(val latIndex: Int, val lonIndex: Int) {
    val lat: Double get() = (latIndex + HALF) * WeatherCache.CELL_DEG
    val lon: Double get() = (lonIndex + HALF) * WeatherCache.CELL_DEG

    companion object {
        private const val HALF = 0.5

        @JvmStatic
        fun of(lat: Double, lon: Double) =
            WeatherCell(floor(lat / WeatherCache.CELL_DEG).toInt(), floor(lon / WeatherCache.CELL_DEG).toInt())
    }
}

/**
 * Forecast hours by cell, kept on disk by the app between recalculations and trips. Text format, one hour per line:
 * `latIndex;lonIndex;timeMs;tempC;windMps;windFromDeg;precipMmH;fetchedMs`. Expired hours are dropped.
 */
class WeatherCache(points: Map<WeatherCell, List<WeatherPoint>> = emptyMap()) {
    private val cells = HashMap(points)

    @Synchronized
    fun put(cell: WeatherCell, hours: List<WeatherPoint>) {
        cells[cell] = hours.sortedBy { it.timeMs }
    }

    @Synchronized
    fun hours(cell: WeatherCell): List<WeatherPoint> = cells[cell].orEmpty()

    /** Whether [cell] needs a download at [nowMs]: nothing kept, or fetched more than [REFRESH_MS] ago. */
    @Synchronized
    fun needsFetch(cell: WeatherCell, nowMs: Long): Boolean {
        val fetched = cells[cell]?.maxOfOrNull { it.fetchedMs } ?: return true
        return nowMs - fetched > REFRESH_MS
    }

    /** Everything kept, for [WeatherField]. */
    @Synchronized
    fun all(): List<WeatherPoint> = cells.values.flatten()

    @Synchronized
    fun serialize(nowMs: Long): String = buildString {
        for ((cell, hours) in cells) {
            for (h in hours) {
                if (h.timeMs < nowMs - KEEP_PAST_MS) continue
                append(cell.latIndex).append(';').append(cell.lonIndex).append(';').append(h.timeMs).append(';')
                append(h.tempC).append(';').append(h.windSpeedMps).append(';').append(h.windFromDeg).append(';')
                append(h.precipitationMmH).append(';').append(h.fetchedMs).append('\n')
            }
        }
    }

    companion object {
        /** 0.1° ≈ 11 km: finer than the forecast's own resolution needs. */
        const val CELL_DEG = 0.1

        /** MET Norway updates its model about every hour; VoltNav asks again after 2 h. */
        const val REFRESH_MS = 2 * 3_600_000L
        const val KEEP_PAST_MS = 6 * 3_600_000L

        @JvmStatic
        fun parse(text: String): WeatherCache {
            val cells = HashMap<WeatherCell, MutableList<WeatherPoint>>()
            for (line in text.lineSequence()) {
                val n = line.split(';').mapNotNull { it.toDoubleOrNull() }
                if (n.size != FIELDS) continue
                val cell = WeatherCell(n[0].toInt(), n[1].toInt())
                cells.getOrPut(cell) { ArrayList() } +=
                    WeatherPoint(cell.lat, cell.lon, n[2].toLong(), n[3], n[4], n[5], n[6], n[7].toLong())
            }
            return WeatherCache(cells)
        }

        private const val FIELDS = 8
    }
}

/**
 * Forecast hours around a route, looked up by place and time of passage: the closest kept place (within
 * [MAX_DISTANCE_KM]) and, there, the closest hour (within [MAX_HOURS_AWAY]). Null outside: the caller falls back to
 * a measure or the seasonal default.
 */
class WeatherField(points: List<WeatherPoint>, private val nowMs: Long) {
    private val byPlace = points.groupBy { it.lat to it.lon }.mapValues { (_, v) -> v.sortedBy { it.timeMs } }

    val isEmpty: Boolean get() = byPlace.isEmpty()

    fun at(lat: Double, lon: Double, timeMs: Long): Pair<WeatherPoint, WeatherSource>? {
        if (byPlace.isEmpty() || !lat.isFinite() || !lon.isFinite()) return null
        val place = byPlace.keys.minBy { Geo.distanceKm(lat, lon, it.first, it.second) }
        if (Geo.distanceKm(lat, lon, place.first, place.second) > MAX_DISTANCE_KM) return null
        val hour = byPlace.getValue(place).minBy { abs(it.timeMs - timeMs) }
        if (abs(hour.timeMs - timeMs) > MAX_HOURS_AWAY * MS_PER_HOUR) return null
        val source = if (nowMs - hour.fetchedMs > FRESH_MS) WeatherSource.CACHED_FORECAST else WeatherSource.FORECAST
        return hour to source
    }

    companion object {
        const val MAX_DISTANCE_KM = 40.0
        const val MAX_HOURS_AWAY = 3
        const val FRESH_MS = 3 * 3_600_000L
        private const val MS_PER_HOUR = 3_600_000L
    }
}

/**
 * Where to ask the weather along a route: the start, then a point every [spacingKm], and the destination, each with
 * its time of passage. A 30 km trip asks 2 places, Rural start to Royan (about 700 km) 15: never one per segment.
 */
object RouteWeatherPlan {
    const val DEFAULT_SPACING_KM = 50.0

    data class Sample(val cell: WeatherCell, val lat: Double, val lon: Double, val passMs: Long)

    @JvmStatic
    fun samples(
        segments: List<RouteSegment>,
        departureMs: Long,
        spacingKm: Double = DEFAULT_SPACING_KM,
    ): List<Sample> {
        val out = LinkedHashMap<WeatherCell, Sample>()
        var km = 0.0
        var seconds = 0.0
        var nextKm = 0.0
        for ((i, s) in segments.withIndex()) {
            val due = km >= nextKm || i == segments.lastIndex
            if (due && s.lat.isFinite() && s.lon.isFinite()) {
                val cell = WeatherCell.of(s.lat, s.lon)
                out.putIfAbsent(cell, Sample(cell, s.lat, s.lon, departureMs + (seconds * MS_PER_S).roundToLong()))
                nextKm = km + spacingKm
            }
            km += s.lengthKm
            seconds += s.lengthKm / s.speedKmh.coerceAtLeast(PhysicsEnergyModel.MIN_SPEED_KMH) * S_PER_H
        }
        return out.values.toList()
    }

    private const val MS_PER_S = 1000.0
    private const val S_PER_H = 3600.0
}

/**
 * Climate default when no forecast and no measure exist: mean daily temperature of northern France by month (Météo-
 * France 1991-2020 normals for Abbeville/Lille, rounded), minus [NIGHT_DROP_C] at night. It is a fallback of known
 * low quality: the report says so and the prudent estimate widens ([EnergyUncertainty]).
 */
object SeasonalDefaults {
    private val MONTHLY_MEAN_C = doubleArrayOf(4.0, 4.5, 7.0, 9.5, 13.0, 15.5, 18.0, 18.0, 15.5, 12.0, 7.5, 4.5)
    const val NIGHT_DROP_C = 3.0
    private const val NIGHT_FROM_H = 19
    private const val NIGHT_TO_H = 8

    @JvmStatic
    fun tempC(timeMs: Long, lon: Double = 2.0): Double {
        val utc = Instant.ofEpochMilli(timeMs).atOffset(ZoneOffset.UTC)
        // Solar hour from the longitude: no time zone data needed.
        val hour = ((utc.hour + (if (lon.isFinite()) lon / DEG_PER_HOUR else 0.0)) % HOURS + HOURS) % HOURS
        val night = hour >= NIGHT_FROM_H || hour < NIGHT_TO_H
        return MONTHLY_MEAN_C[utc.monthValue - 1] - if (night) NIGHT_DROP_C else 0.0
    }

    private const val DEG_PER_HOUR = 15.0
    private const val HOURS = 24.0
}

/** Heading in degrees (0 = north, 90 = east) from one point to another; NaN when they coincide. */
internal fun headingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dy = lat2 - lat1
    val dx = (lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
    if (dx == 0.0 && dy == 0.0) return Double.NaN
    return (Math.toDegrees(kotlin.math.atan2(dx, dy)) + FULL_TURN) % FULL_TURN
}

private const val FULL_TURN = 360.0
