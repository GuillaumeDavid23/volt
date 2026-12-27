package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin

/** An outside temperature read on the car (OBD2 or the Android Auto host), with when and how it was obtained. */
data class OutsideReading(val tempC: Double, val atMs: Long, val origin: DataOrigin)

/**
 * When the car's own outside temperature beats a forecast (docs/volt/ENERGY_MODEL.md §4).
 *
 * "Reliable and recent" means all of:
 *  - read on the car ([DataOrigin.MEASURED]: OBD2 or the car host); simulated, typed and estimated values never count;
 *  - within [MIN_C]..[MAX_C] (a sensor fault or a wrong decoding reads -40 °C or 0x7F);
 *  - at most [MAX_AGE_MS] old, and not dated more than [BatteryState.CLOCK_SKEW_MS] in the future.
 *
 * A reliable reading is used for the stretch the car will drive within [NEAR_MS] of it; later stretches (further
 * along the route, later in time) use the forecast when there is one, and the reading only when there is none, then
 * marked [WeatherSource.MEASURED_EXTRAPOLATED] (an assumption, never shown as measured there).
 */
object OutsideTemperature {
    const val MIN_C = -35.0
    const val MAX_C = 50.0

    /** The car's sensor follows the air within minutes; older, the car may have moved far or parked in the sun. */
    const val MAX_AGE_MS = 10 * 60_000L

    /** About 30-60 km ahead: weather rarely changes much over that span, forecasts do it better beyond. */
    const val NEAR_MS = 30 * 60_000L

    /** Without a forecast, a reading of today is no guess for tomorrow: the season is. */
    const val CARRY_MS = 12 * 3_600_000L

    @JvmStatic
    fun reliable(reading: OutsideReading, nowMs: Long): Boolean {
        val age = nowMs - reading.atMs
        return reading.origin == DataOrigin.MEASURED && reading.tempC.isFinite() && reading.tempC in MIN_C..MAX_C &&
            age <= MAX_AGE_MS && age >= -BatteryState.CLOCK_SKEW_MS
    }

    /** The outside temperature of [battery] when it is reliable at [nowMs], else null. */
    @JvmStatic
    fun of(battery: BatteryState?, nowMs: Long): OutsideReading? {
        val b = battery ?: return null
        val temp = b.outsideTempC ?: return null
        return OutsideReading(temp, b.timestampMs, b.origin).takeIf { reliable(it, nowMs) }
    }
}
