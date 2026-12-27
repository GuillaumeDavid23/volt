package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import kotlin.math.roundToLong

/**
 * Everything around the car the physics model needs and the route does not carry: forecasts along the way, the
 * outside and battery temperatures read on the car, the departure time and whether the cabin starts cold. Immutable:
 * the app swaps a new one in when the weather arrives or a reading changes.
 *
 * @param measuredOutsideC outside temperature read on the car, already found reliable ([OutsideTemperature]). It wins
 * over the forecast for the segments passed within [OutsideTemperature.NEAR_MS] of [measuredOutsideAtMs]; further on
 * the forecast wins, and without one the reading is carried there as [WeatherSource.MEASURED_EXTRAPOLATED].
 * @param measuredOutsideAtMs time of that reading; null = at [departureMs].
 * @param batteryTempC pack temperature read and validated on the car; null keeps the model's estimate.
 * @param departureMs time of the first route point; segment times are added to it for the forecast lookup.
 * @param cabinCold the trip starts from a parked car: the cabin warm-up is counted on the first segment.
 * @param packReadingC last battery temperature read on the car ([fr.hexoria.volt.ev.BatteryState.packTempReadingC]),
 * for what was learned by battery temperature; a pack changes slowly, it holds [PACK_HOLDS_MS] after
 * [packReadingAtMs].
 */
data class EnergyEnvironment(
    val weather: WeatherField? = null,
    val measuredOutsideC: Double? = null,
    val measuredOutsideAtMs: Long? = null,
    val batteryTempC: Double? = null,
    val departureMs: Long = System.currentTimeMillis(),
    val cabinCold: Boolean = true,
    val packReadingC: Double? = null,
    val packReadingAtMs: Long = 0L,
) {
    /** Conditions of [segment] and where its weather comes from; explicit [conditions] values win. */
    fun resolve(segment: RouteSegment, conditions: TripConditions): Pair<SegmentConditions, WeatherSource> {
        val passMs = departureMs + if (segment.startS.isFinite()) (segment.startS * MS_PER_S).roundToLong() else 0L
        val forecast = weather?.at(segment.lat, segment.lon, passMs)
        val explicit = conditions.outsideTempC
        val near = outsideRead(passMs, OutsideTemperature.NEAR_MS)
        val carried = outsideRead(passMs, OutsideTemperature.CARRY_MS)
        val (temp, source) = when {
            explicit != null -> explicit to WeatherSource.MEASURED
            near != null -> near to WeatherSource.MEASURED
            forecast != null -> forecast.first.tempC to forecast.second
            carried != null -> carried to WeatherSource.MEASURED_EXTRAPOLATED
            else -> SeasonalDefaults.tempC(passMs, segment.lon) to WeatherSource.SEASONAL_DEFAULT
        }
        val point = forecast?.first
        return SegmentConditions(
            outsideTempC = temp,
            windSpeedMps = point?.windSpeedMps ?: 0.0,
            windFromDeg = point?.windFromDeg ?: Double.NaN,
            precipitationMmH = point?.precipitationMmH ?: 0.0,
            snow = point?.snow == true,
            batteryTempC = batteryTempC,
            hvacOn = conditions.hvacOn,
            cabinWarmUp = cabinCold,
            packTempC = packReadingC?.takeIf { passMs - packReadingAtMs <= PACK_HOLDS_MS }
                ?: batteryTempC ?: (temp + PhysicsEnergyModel.PARKED_BATTERY_OFFSET_C),
        ) to source
    }

    /** The temperature read on the car, for a stretch driven at most [withinMs] later. */
    private fun outsideRead(passMs: Long, withinMs: Long): Double? =
        measuredOutsideC?.takeIf { passMs - (measuredOutsideAtMs ?: departureMs) <= withinMs }

    companion object {
        private const val MS_PER_S = 1000.0

        /** Several hundred kg of battery follow the weather over many hours. */
        const val PACK_HOLDS_MS = 3 * 3_600_000L
    }
}

/**
 * How far a prediction may be off, as a share of the energy (about one standard deviation). The parts are
 * independent and added in quadrature; learning on real trips narrows the model part. These shares are VoltNav's
 * own choices, documented in docs/volt/ENERGY_MODEL.md §5, to be revised with measured trips.
 */
object EnergyUncertainty {
    const val PUBLISHED_PARAMS = 0.10
    const val CLASS_DEFAULT_PARAMS = 0.18

    /** Published figures with an estimated one (a frontal area, a heater): between the two. */
    const val PARTLY_PUBLISHED_PARAMS = 0.14
    const val FORECAST = 0.04
    const val CACHED_FORECAST = 0.06
    const val MEASURED_TEMPERATURE = 0.05

    /** The car's reading carried beyond its near horizon without a forecast: between a forecast and a default. */
    const val EXTRAPOLATED_TEMPERATURE = 0.08
    const val SEASONAL_DEFAULT = 0.12
    const val NO_ELEVATION = 0.05

    /** Learning narrows the model part as √(K / (K + km)), never below [MIN_MODEL]. */
    const val LEARNING_KM = 150.0
    const val MIN_MODEL = 0.04

    /** How many shares the prudent estimate adds to the central one (≈ 84 % one-sided for a normal error). */
    const val PRUDENT_SIGMAS = 1.0

    @JvmStatic
    fun share(origin: ParamOrigin, weather: WeatherSource, elevationKnown: Boolean, learnedKm: Double): Double {
        val base = when (origin) {
            ParamOrigin.PUBLISHED -> PUBLISHED_PARAMS
            ParamOrigin.PARTLY_PUBLISHED -> PARTLY_PUBLISHED_PARAMS
            ParamOrigin.CLASS_DEFAULT -> CLASS_DEFAULT_PARAMS
        }
        val model = (base * kotlin.math.sqrt(LEARNING_KM / (LEARNING_KM + learnedKm.coerceAtLeast(0.0))))
            .coerceAtLeast(MIN_MODEL)
        val weatherShare = when (weather) {
            WeatherSource.FORECAST -> FORECAST
            WeatherSource.CACHED_FORECAST -> CACHED_FORECAST
            WeatherSource.MEASURED -> MEASURED_TEMPERATURE
            WeatherSource.MEASURED_EXTRAPOLATED -> EXTRAPOLATED_TEMPERATURE
            WeatherSource.SEASONAL_DEFAULT -> SEASONAL_DEFAULT
        }
        val elevation = if (elevationKnown) 0.0 else NO_ELEVATION
        return kotlin.math.sqrt(model * model + weatherShare * weatherShare + elevation * elevation)
    }
}
