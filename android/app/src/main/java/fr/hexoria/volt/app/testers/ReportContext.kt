package fr.hexoria.volt.app.testers

import android.content.Context
import android.location.Location
import android.os.Build
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.VoltLifecycle
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.ui.VoltTripFeedback
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.testers.ReportMarker
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** What can go with a report. The preview is built from the very maps that are sent, so it cannot leave out a field. */
object ReportContext {
    private const val STOPPED_MPS = 1.4
    private const val FRESH_MS = 10_000L
    private const val HERE_MS = 2 * 60_000L

    private val LABELS = mapOf(
        "time" to R.string.volt_testers_ctx_time,
        "app" to R.string.volt_testers_ctx_app,
        "android" to R.string.volt_testers_ctx_android,
        "phone" to R.string.volt_testers_ctx_phone,
        "navigating" to R.string.volt_testers_ctx_navigating,
        "remaining_km" to R.string.volt_testers_ctx_remaining_km,
        "stops_ahead" to R.string.volt_testers_ctx_stops_ahead,
        "recalculations" to R.string.volt_testers_ctx_recalculations,
        "battery_pct" to R.string.volt_testers_ctx_battery_pct,
        "battery_source" to R.string.volt_testers_ctx_battery_source,
        "vehicle" to R.string.volt_testers_ctx_vehicle,
        "android_auto" to R.string.volt_testers_ctx_android_auto,
        "trip_min" to R.string.volt_testers_ctx_trip_min,
        "trip_km" to R.string.volt_testers_ctx_trip_km,
        "rating" to R.string.volt_testers_ctx_rating,
        "lat" to R.string.volt_testers_ctx_lat,
        "lon" to R.string.volt_testers_ctx_lon,
        "destination_lat" to R.string.volt_testers_ctx_destination_lat,
        "destination_lon" to R.string.volt_testers_ctx_destination_lon,
    )

    /** This moment, kept on the phone. Main thread. */
    fun now(context: Context) = ReportMarker(System.currentTimeMillis(), technical(), place(context))

    private fun technical(): Map<String, Any?> {
        val s = VoltVehicle.snapshot()
        val nav = RoutingController.get().isNavigating
        val left = if (nav) Framework.nativeGetRouteFollowingInfo()?.distToTarget else null
        return linkedMapOf(
            "app" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "android" to Build.VERSION.RELEASE,
            "phone" to Build.MODEL,
            "navigating" to nav,
            "remaining_km" to left?.let { (it.mDistance * km(it.mUnits) * 10).roundToInt() / 10.0 },
            "stops_ahead" to if (nav) VoltNavBattery.chargingStopsAheadCount() else null,
            "recalculations" to if (nav) VoltTripFeedback.recalculations else null,
            "battery_pct" to s.battery?.socPercent?.roundToInt(),
            "battery_source" to s.source?.name?.lowercase(),
            "vehicle" to s.vehicle.id,
            "android_auto" to VoltLifecycle.carConnected,
        ).filterValues { it != null }
    }

    private fun km(unit: Distance.Units) = when (unit) {
        Distance.Units.Meters -> 0.001
        Distance.Units.Kilometers -> 1.0
        Distance.Units.Feet -> 0.0003048
        Distance.Units.Miles -> 1.609344
    }

    private fun place(context: Context): Map<String, Any?> {
        val here = recent(MwmApplication.from(context).locationHelper.savedLocation, System.currentTimeMillis())
        val to = RoutingController.get().run { if (isNavigating) endPoint else null }
        return linkedMapOf(
            "lat" to here?.latitude,
            "lon" to here?.longitude,
            "destination_lat" to to?.lat,
            "destination_lon" to to?.lon,
        ).filterValues { it != null }
    }

    /** The report says « here »: a position from before is not that. */
    internal fun recent(l: Location?, nowMs: Long): Location? = l?.takeIf { nowMs - it.time < HERE_MS }

    /** Whether the car moves: a recent position faster than a walk. Unknown counts as stopped. */
    fun driving(context: Context): Boolean {
        val l = MwmApplication.from(context).locationHelper.savedLocation ?: return false
        return l.hasSpeed() && l.speed > STOPPED_MPS && System.currentTimeMillis() - l.time < FRESH_MS
    }

    /** One line per value, as it will be sent. */
    fun preview(context: Context, timeMs: Long, fields: Map<String, Any?>): String =
        (mapOf<String, Any?>("time" to DateFormat.getDateTimeInstance().format(Date(timeMs))) + fields)
            .map { (k, v) ->
                val label = LABELS[k]?.let(context::getString) ?: k
                val value = when (v) {
                    true -> context.getString(R.string.volt_testers_yes)
                    false -> context.getString(R.string.volt_testers_no)
                    else -> v.toString()
                }
                "$label : $value"
            }.joinToString("\n")
}
