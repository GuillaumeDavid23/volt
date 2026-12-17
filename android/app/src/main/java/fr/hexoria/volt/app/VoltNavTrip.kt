package fr.hexoria.volt.app

import android.content.Context
import android.text.format.DateFormat
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteProfileCache
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.NextStop
import fr.hexoria.volt.ev.nav.StopAhead
import fr.hexoria.volt.ev.trip.TripStop
import java.util.Date
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Active navigation figures for the phone panel and the notification: arrival at the destination with the planned
 * charging time, the next charging stop and the battery now and at the destination, each with where it comes from.
 * Reads the plan (VoltAutoStops, VoltTripPrep, VoltChargeStore) without changing it. Main thread only.
 */
object VoltNavTrip {
    /** Destination battery: an estimate from the live level, or the plan's figure when charging stops are ahead. */
    data class Destination(val socPercent: Double?, val planned: Boolean, val level: VoltNavBattery.Level)

    /** Everything the panel shows, already worded. Null fields are hidden, never replaced by a guess. */
    data class Panel(
        val arrivalClock: String,
        val totalSeconds: Long,
        /** Under the remaining time: the charging time it includes, or that some is not counted. */
        val chargeNote: String?,
        val socNow: String?,
        val socNowSource: String?,
        val socDest: String?,
        val socDestLabel: String?,
        val destLevel: VoltNavBattery.Level,
        val nextName: String?,
        val nextDetail: String?,
    )

    private val profile = RouteProfileCache()
    private var generation = 0
    private var listening = false

    /** The summary of the current route, or null when the router gives nothing usable. */
    @JvmStatic
    fun summary(context: Context, info: RoutingInfo, nowMs: Long = System.currentTimeMillis()): NavTripSummary? {
        if (info.totalTimeInSeconds <= 0) return null
        listen()
        val remainingKm = VoltNavBattery.remainingKm(info)
        val stops = Framework.nativeGetRoutePoints()
            .filter { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
            .map { stopAhead(it, remainingKm) }
        val charging = VoltChargeStore.active(context)?.progressAt(nowMs)?.remainingMin
            ?.takeIf { it.isFinite() }?.let { (it * SECONDS_PER_MIN).roundToLong() }
        return NavTripSummary.compute(nowMs, info.totalTimeInSeconds.toLong(), remainingKm, stops, charging)
    }

    /** The panel for [info], or null when the router gives nothing usable yet. */
    @JvmStatic
    fun panel(context: Context, info: RoutingInfo): Panel? {
        val now = System.currentTimeMillis()
        val summary = summary(context, info, now) ?: return null
        val telemetry = VoltVehicle.snapshot(nowMs = now)
        val battery = telemetry.battery?.takeIf { telemetry.usable }
        return panel(context, summary, battery, destination(info, summary))
    }

    /** Wording of [summary]; separate from the route reads so it can be tested without the map engine. */
    @JvmStatic
    fun panel(context: Context, summary: NavTripSummary, battery: BatteryState?, dest: Destination?): Panel {
        val times = summary.times
        val chargeNote = when {
            summary.chargeTimeUnknown -> context.getString(R.string.volt_nav_duration_charge_unknown)

            times.chargeSeconds > 0 ->
                context.getString(R.string.volt_nav_duration_charge, duration(context, times.chargeSeconds))

            else -> null
        }
        val next = summary.next
        return Panel(
            arrivalClock = clock(context, times.arrivalMs),
            totalSeconds = times.totalSeconds,
            chargeNote = chargeNote,
            socNow = battery?.let { percent(context, it.socPercent) },
            socNowSource = battery?.let { context.getString(sourceLabel(it)) },
            socDest = dest?.socPercent?.let { percent(context, it) },
            socDestLabel = dest?.let { destLabel(context, it) },
            destLevel = dest?.level ?: VoltNavBattery.Level.NORMAL,
            nextName = next?.let { it.name ?: context.getString(R.string.volt_nav_next_unnamed) },
            nextDetail = next?.let { nextDetail(context, it) },
        )
    }

    private fun destLabel(context: Context, dest: Destination): String = context.getString(
        when {
            dest.socPercent == null -> R.string.volt_nav_dest_insufficient
            dest.planned -> R.string.volt_nav_dest_planned
            else -> R.string.volt_nav_dest_estimated
        },
    )

    private fun nextDetail(context: Context, next: NextStop): String? = listOfNotNull(
        next.km?.let { context.getString(R.string.volt_nav_next_km, it.roundToInt()) },
        next.arrivalMs?.let { context.getString(R.string.volt_nav_next_arrival, clock(context, it)) },
        next.plannedArrivalSocPercent?.let {
            context.getString(R.string.volt_nav_next_soc, it.roundToInt().coerceAtLeast(0))
        },
        next.chargeSeconds?.let { context.getString(R.string.volt_nav_next_charge, duration(context, it)) },
    ).joinToString(SEPARATOR).ifEmpty { null }

    /** Battery and next charging stop lines of the notification, with the same provenance as the panel. */
    @JvmStatic
    fun notificationLines(context: Context, panel: Panel): List<String> {
        val battery = when {
            panel.socNow == null -> null

            panel.socDest != null -> context.getString(
                R.string.volt_notif_battery_dest,
                panel.socNow,
                panel.socNowSource,
                panel.socDest,
                panel.socDestLabel,
            )

            else -> context.getString(R.string.volt_notif_battery, panel.socNow, panel.socNowSource)
        }
        val next = panel.nextName?.let {
            context.getString(
                R.string.volt_notif_next_stop,
                listOfNotNull(it, panel.nextDetail).joinToString(SEPARATOR),
            )
        }
        return listOfNotNull(battery, next)
    }

    /** Name of the destination, or null when unnamed. */
    @JvmStatic
    fun destinationName(): String? = Framework.nativeGetRoutePoints()
        .firstOrNull { it.mPointType == RouteMarkType.Finish }?.mTitle?.trim()?.takeIf { it.isNotEmpty() }

    @JvmStatic
    fun duration(context: Context, seconds: Long): String {
        val minutes = (seconds + SECONDS_PER_MIN - 1) / SECONDS_PER_MIN
        return if (minutes < MIN_PER_HOUR) {
            context.getString(R.string.volt_nav_min, minutes.toInt())
        } else {
            context.getString(
                R.string.volt_nav_h_min,
                (minutes / MIN_PER_HOUR).toInt(),
                (minutes % MIN_PER_HOUR).toInt(),
            )
        }
    }

    private fun destination(info: RoutingInfo, summary: NavTripSummary): Destination? {
        if (summary.stopsAhead > 0) {
            // With charging ahead the destination level depends on the charges: only the plan knows it.
            val planned = VoltTripPrep.options.active?.takeIf { it.checked }?.arrivalSocPercent
                ?: VoltTripPrep.lastCheck?.arrivalSocPercent ?: VoltTripPrep.lastPlan?.arrivalSocPercent
            return planned?.let { Destination(it, planned = true, level = levelOf(it)) }
        }
        return when (val e = VoltNavBattery.estimate(info)) {
            is ArrivalEstimate.Ok -> Destination(e.socPercent, false, VoltNavBattery.Level.NORMAL)
            is ArrivalEstimate.Low -> Destination(e.socPercent, false, VoltNavBattery.Level.WARNING)
            is ArrivalEstimate.Insufficient -> Destination(null, false, VoltNavBattery.Level.ALERT)
            is ArrivalEstimate.ChargingPlanned, null -> null
        }
    }

    private fun levelOf(soc: Double) = if (soc < ArrivalEstimate.LOW_ARRIVAL_SOC_PERCENT) {
        VoltNavBattery.Level.WARNING
    } else {
        VoltNavBattery.Level.NORMAL
    }

    private fun stopAhead(p: RouteMarkData, remainingKm: Double?): StopAhead {
        val entry = VoltAutoStops.chargeEntry(p)
        // Same figures as the trip sheet: the checked TripOption of the route being followed, else the plan.
        val planned = entry?.stationId?.let { id -> shownStop(id) }?.charge ?: entry?.stop
        val title = p.mTitle?.removePrefix(ChargingStopMarks.title(""))?.trim()?.takeIf { it.isNotEmpty() }
        return StopAhead(
            name = planned?.stationOnRoute?.station?.let { ChargerNames.readable(it) } ?: title,
            kmAhead = remainingKm?.let { kmTo(p, it) },
            plannedArrivalSocPercent = planned?.arrivalSocPercent,
            chargeSeconds = planned?.chargeTimeS?.takeIf { it.isFinite() }?.roundToLong(),
        )
    }

    /** The stop at [stationId] of the shown, checked route of the preparation (what the sheet showed). */
    private fun shownStop(stationId: String): TripStop? = VoltTripPrep.options.active?.takeIf { it.checked }
        ?.stops?.firstOrNull { it.charge.stationOnRoute.station.id == stationId }

    private fun kmTo(p: RouteMarkData, remainingKm: Double): Double? {
        val corridor = profile.corridor(generation, remainingKm) {
            Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
        }
        return corridor?.kmAhead(p.mLat, p.mLon, remainingKm)
    }

    private fun listen() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener { generation++ }
    }

    private fun percent(context: Context, soc: Double) =
        context.getString(R.string.volt_nav_soc_value, soc.roundToInt().coerceIn(0, MAX_PERCENT))

    private fun sourceLabel(battery: BatteryState): Int = when (battery.origin) {
        DataOrigin.SIMULATED -> R.string.volt_nav_soc_simulated
        DataOrigin.MANUAL -> R.string.volt_nav_soc_manual
        DataOrigin.ESTIMATED -> R.string.volt_nav_soc_estimated
        else -> R.string.volt_nav_soc_measured
    }

    private fun clock(context: Context, epochMs: Long): String = DateFormat.getTimeFormat(context).format(Date(epochMs))

    private const val SEPARATOR = " · "
    private const val SECONDS_PER_MIN = 60L
    private const val MIN_PER_HOUR = 60L
    private const val MAX_PERCENT = 100
}
