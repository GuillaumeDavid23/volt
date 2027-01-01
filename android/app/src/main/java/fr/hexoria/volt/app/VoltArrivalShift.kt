package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.util.StringUtils

/**
 * The route ends beside the destination: its street is closed at that time (market, school hours), or no road goes
 * there. Said before the departure and again near the end, so that the driver does not look for the place at the last
 * turn.
 */
object VoltArrivalShift {
    private const val NEAR_END_M = 1_000.0

    /** Null most of the time: the route ends at the destination. */
    @JvmStatic
    fun text(context: Context): String? {
        val (meters, closed) = Framework.nativeGetVoltArrivalShift() ?: return null
        return text(context, StringUtils.nativeFormatDistance(meters).toString(context), closed > 0)
    }

    @JvmStatic
    fun nearTheEnd(context: Context, left: Distance): String? = if (isNear(left)) text(context) else null

    @VisibleForTesting
    internal fun text(context: Context, distance: String, closed: Boolean): String = context.getString(
        when {
            !closed -> R.string.volt_arrival_beside
            VoltDeparture.isPlanned -> R.string.volt_arrival_closed_then
            else -> R.string.volt_arrival_closed_now
        },
        distance,
    )

    @VisibleForTesting
    internal fun isNear(left: Distance): Boolean = left.isValid && when (left.mUnits) {
        Distance.Units.Meters -> left.mDistance <= NEAR_END_M
        Distance.Units.Kilometers -> left.mDistance * M_PER_KM <= NEAR_END_M
        Distance.Units.Feet -> left.mDistance * M_PER_FOOT <= NEAR_END_M
        Distance.Units.Miles -> left.mDistance * M_PER_MILE <= NEAR_END_M
    }

    private const val M_PER_KM = 1_000.0
    private const val M_PER_FOOT = 0.3048
    private const val M_PER_MILE = 1_609.344
}
