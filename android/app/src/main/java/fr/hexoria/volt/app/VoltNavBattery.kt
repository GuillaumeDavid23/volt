package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/** Battery line of the phone navigation panel. */
object VoltNavBattery {
    /** How the line is drawn: an insufficient range is an alert, a low arrival a warning. */
    enum class Level { NORMAL, WARNING, ALERT }

    data class Line(val text: String, val level: Level)

    /**
     * The battery line, or null without a fresh battery reading or usable route numbers, so the panel never shows an
     * invented or outdated value. A deficit says a charge is needed, never a meaningless « 161 % missing ».
     */
    @JvmStatic
    fun arrivalLine(context: Context, info: RoutingInfo): Line? {
        val estimate = estimate(info) ?: return null
        val tag = if (estimate.simulated) context.getString(R.string.volt_sim_prefix) else ""
        return when (estimate) {
            is ArrivalEstimate.Ok -> Line(
                context.getString(R.string.volt_nav_battery_arrival, tag, estimate.socPercent.roundToInt()),
                Level.NORMAL,
            )

            is ArrivalEstimate.Low -> Line(
                context.getString(R.string.volt_nav_battery_low, tag, estimate.socPercent.roundToInt()),
                Level.WARNING,
            )

            is ArrivalEstimate.Insufficient -> Line(
                context.getString(R.string.volt_nav_battery_insufficient, tag),
                Level.ALERT,
            )

            is ArrivalEstimate.ChargingPlanned -> Line(
                context.getString(R.string.volt_nav_battery_charging_planned, tag),
                Level.NORMAL,
            )
        }
    }

    /** Arrival estimate for the current route, also used by Android Auto. */
    @JvmStatic
    fun estimate(info: RoutingInfo): ArrivalEstimate? {
        val distance = info.distToTarget ?: return null
        if (!distance.isValid) return null
        val km = VoltVehicle.remainingKm(toKm(distance), info.completionPercent)
        return VoltVehicle.snapshot(km, info.totalTimeInSeconds.toDouble(), chargingStopsAhead()).arrival
    }

    /** True while a charging stop added by Volt is still ahead on the route. */
    @JvmStatic
    fun chargingStopsAhead(): Boolean = chargingStopsAheadCount() > 0

    /** Charging stops added by Volt and not passed yet. */
    @JvmStatic
    fun chargingStopsAheadCount(): Int = Framework.nativeGetRoutePoints().count {
        !it.mIsPassed && VoltAutoStops.isChargingStop(it)
    }

    /** Colors of a battery line, shared by the navigation panel and the route planning panel. */
    data class Look(@DrawableRes val background: Int, @ColorRes val icon: Int, @ColorRes val text: Int)

    @JvmStatic
    fun look(level: Level): Look = when (level) {
        Level.ALERT -> Look(R.drawable.bg_volt_battery_alert, R.color.volt_danger, R.color.volt_on_danger_container)
        Level.WARNING -> Look(R.drawable.bg_volt_battery_low, R.color.volt_warning, R.color.volt_on_surface)
        Level.NORMAL -> Look(R.drawable.bg_volt_battery, R.color.volt_success, R.color.volt_on_surface)
    }

    /** Distance left on the route in km, or null when the router has none. */
    @JvmStatic
    fun remainingKm(info: RoutingInfo): Double? = info.distToTarget?.takeIf { it.isValid }
        ?.let { VoltVehicle.remainingKm(toKm(it), info.completionPercent) }
        ?.takeIf { it.isFinite() }

    @Suppress("MagicNumber")
    internal fun toKm(distance: Distance): Double = when (distance.mUnits) {
        Distance.Units.Meters -> distance.mDistance / 1000.0
        Distance.Units.Kilometers -> distance.mDistance
        Distance.Units.Feet -> distance.mDistance * 0.0003048
        Distance.Units.Miles -> distance.mDistance * 1.609344
        null -> Double.NaN
    }
}
