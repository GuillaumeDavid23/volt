package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/** Battery line of the phone navigation panel. */
object VoltNavBattery {
    /**
     * "48 % at arrival (estimate)", prefixed when the reading is simulated. Null without a fresh battery
     * reading, so the panel never shows an invented or outdated value.
     */
    @JvmStatic
    fun arrivalLabel(context: Context, info: RoutingInfo): String? {
        val distance = info.distToTarget ?: return null
        if (!distance.isValid) return null
        val battery = VoltVehicle.freshBattery() ?: return null
        val arrival = VoltVehicle.arrivalSocPercent(toKm(distance), info.totalTimeInSeconds.toDouble()) ?: return null
        val tag = if (battery.origin == DataOrigin.SIMULATED) context.getString(R.string.volt_sim_prefix) else ""
        return context.getString(R.string.volt_nav_battery_arrival, tag, arrival.coerceAtLeast(0.0).roundToInt())
    }

    @Suppress("MagicNumber")
    private fun toKm(distance: Distance): Double = when (distance.mUnits) {
        Distance.Units.Meters -> distance.mDistance / 1000.0
        Distance.Units.Kilometers -> distance.mDistance
        Distance.Units.Feet -> distance.mDistance * 0.0003048
        Distance.Units.Miles -> distance.mDistance * 1.609344
        null -> 0.0
    }
}
