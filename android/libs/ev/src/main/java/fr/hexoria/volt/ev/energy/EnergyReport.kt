package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.TripConditions
import fr.hexoria.volt.ev.range.LearnedConsumption

/** What the learned correction rests on, for the energy report. */
data class CalibrationState(
    val engineVersion: String,
    val active: Boolean,
    val trips: Int,
    val km: Double,
    val measured: Boolean,
    val globalFactor: Double,
    /** A factor learned against an older engine, kept for reference and not applied. */
    val legacyFactor: Double?,
    /** What the previous engine's windows start the learning from, 1.0 when they ask for nothing more. */
    val startFactor: Double = 1.0,
) {
    companion object {
        @JvmStatic
        fun of(learned: LearnedConsumption?): CalibrationState = learned?.let {
            CalibrationState(
                it.engineVersion,
                it.active,
                it.trips,
                it.km,
                it.measured,
                it.factor,
                it.legacyFactor,
                it.earlierFactor,
            )
        } ?: CalibrationState(EnergyEngine.VERSION, false, 0, 0.0, false, 1.0, null)
    }
}

/**
 * Energy of a whole route by the physics engine: central and prudent figures, contributions by cause, and what
 * every input rests on. Never a measure: it is what VoltNav expects.
 *
 * @param uncertaintyShare share of the energy the central figure may be off by (about one standard deviation).
 * @param weatherKm route km by weather source (forecast, cache, measure, seasonal default).
 */
data class EnergyPrediction(
    val engineVersion: String,
    val distanceKm: Double,
    val durationS: Double,
    val centralKwh: Double,
    val prudentKwh: Double,
    val uncertaintyShare: Double,
    val contributions: EnergyContributions,
    val weatherKm: Map<WeatherSource, Double>,
    val elevationKnown: Boolean,
    val paramsOrigin: ParamOrigin,
    val paramSources: List<String>,
    val calibration: CalibrationState,
) {
    /** The weather source covering most of the route. */
    val mainWeather: WeatherSource? get() = weatherKm.maxByOrNull { it.value }?.key

    /** Inputs that are defaults rather than data, named for the report ("weather_seasonal_default"…). */
    val fallbacks: List<String>
        get() = buildList {
            if ((weatherKm[WeatherSource.SEASONAL_DEFAULT] ?: 0.0) > 0) add("weather_seasonal_default")
            if ((weatherKm[WeatherSource.CACHED_FORECAST] ?: 0.0) > 0) add("weather_cached_forecast")
            if (!elevationKnown) add("no_elevation")
            if (paramsOrigin == ParamOrigin.CLASS_DEFAULT) add("vehicle_class_default")
            if (paramsOrigin == ParamOrigin.PARTLY_PUBLISHED) add("vehicle_params_partly_estimated")
            if (!calibration.active) add("not_calibrated")
        }

    companion object {
        /**
         * Prediction for [segments] with [estimator] (physics engine required), or null for an empty route or the
         * legacy engine. [elevationKnown]: the route came with map altitudes.
         */
        @JvmStatic
        fun of(
            estimator: EnergyConsumptionEstimator,
            segments: List<RouteSegment>,
            elevationKnown: Boolean,
            conditions: TripConditions = TripConditions(),
        ): EnergyPrediction? {
            val model = estimator.physics ?: return null
            if (segments.isEmpty()) return null
            var total = EnergyContributions()
            val weather = HashMap<WeatherSource, Double>()
            for (s in segments) {
                total += estimator.contributions(s, conditions)
                val source = estimator.weatherSource(s, conditions)
                weather[source] = (weather[source] ?: 0.0) + s.lengthKm
            }
            val main = weather.maxBy { it.value }.key
            val learnedKm = estimator.learned?.takeIf { it.engineVersion == EnergyEngine.VERSION && it.active }?.km
            val share = EnergyUncertainty.PRUDENT_SIGMAS *
                EnergyUncertainty.share(model.params.origin, main, elevationKnown, learnedKm ?: 0.0)
            val central = total.totalWh / WH_PER_KWH
            return EnergyPrediction(
                engineVersion = estimator.engineVersion,
                distanceKm = segments.sumOf { it.lengthKm },
                durationS = segments.sumOf { it.lengthKm / it.speedKmh.coerceAtLeast(1.0) * S_PER_H },
                centralKwh = central,
                prudentKwh = if (central > 0) central * (1 + share) else central,
                uncertaintyShare = share,
                contributions = total,
                weatherKm = weather,
                elevationKnown = elevationKnown,
                paramsOrigin = model.params.origin,
                paramSources = model.params.sources,
                calibration = CalibrationState.of(estimator.learned),
            )
        }

        private const val WH_PER_KWH = 1000.0
        private const val S_PER_H = 3600.0
    }
}

/** How the battery level behind a report was obtained. */
enum class SocSource { OBD2, MANUAL, ESTIMATED, SIMULATED, NONE }

/**
 * Read-only view of one energy estimate for the lab screen (secondary screen; the main UI only shows the arrival
 * percentage and an alert). Built by the app from the same estimator as the figures on screen.
 *
 * @param kwhPerPoint energy of one SoC point used to convert the prediction (capacity × SoH, or the checked energy).
 * @param inTrip the in-trip correction, null before the car has driven far enough on this route.
 */
data class EnergyReport(
    val generatedMs: Long,
    val engineVersion: String,
    val prediction: EnergyPrediction,
    val startSocPercent: Double?,
    val socSource: SocSource,
    val kwhPerPoint: Double,
    val arrivalCentralSocPercent: Double?,
    val arrivalPrudentSocPercent: Double?,
    val inTrip: InTripEstimate?,
) {
    /** Points of battery the route takes, central and prudent. */
    val centralPoints: Double get() = prediction.centralKwh / kwhPerPoint
    val prudentPoints: Double get() = prediction.prudentKwh / kwhPerPoint

    companion object {
        @JvmStatic
        @Suppress("LongParameterList")
        fun of(
            nowMs: Long,
            prediction: EnergyPrediction,
            startSocPercent: Double?,
            socSource: SocSource,
            kwhPerPoint: Double,
            inTrip: InTripEstimate? = null,
        ): EnergyReport {
            val central = startSocPercent?.let { it - prediction.centralKwh / kwhPerPoint }
            val prudent = startSocPercent?.let { it - prediction.prudentKwh / kwhPerPoint }
            return EnergyReport(
                nowMs,
                prediction.engineVersion,
                prediction,
                startSocPercent,
                socSource,
                kwhPerPoint,
                inTrip?.centralArrivalSocPercent ?: central,
                inTrip?.prudentArrivalSocPercent ?: prudent,
                inTrip,
            )
        }
    }
}
