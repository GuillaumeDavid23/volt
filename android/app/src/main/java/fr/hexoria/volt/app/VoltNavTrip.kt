package fr.hexoria.volt.app

import android.content.Context
import android.text.format.DateFormat
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.traffic.TrafficCenter
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteProfileCache
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeStay
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.nav.NavDisplay
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.NextStop
import fr.hexoria.volt.ev.nav.StopAhead
import fr.hexoria.volt.ev.trip.TripStop
import fr.hexoria.volt.ev.ui.EnergyStrip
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
    data class Destination(
        val socPercent: Double?,
        val planned: Boolean,
        val level: VoltNavBattery.Level,
        /** Nobody can tell the level there: said as such, not as a charge needed. */
        val unknown: Boolean = false,
    )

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
        /** Fills the gauge of the arrival icon. */
        val destPercent: Double?,
        val nextName: String?,
        val nextDetail: String?,
        /** Alpha 4.5: direct trip (one line), trip with charging ahead (strip and trio), or nothing known. */
        val energy: NavDisplay.EnergyLayout = NavDisplay.EnergyLayout.NONE,
        /** What is left to drive: car, charging stops ahead, destination. Null on a direct trip. */
        val strip: EnergyStrip? = null,
        /** Trio, middle cell: planned level at the next stop (or its distance when the plan detail is lost). */
        val nextCellValue: String? = null,
        /** Trio, middle cell: the stop's whole name, then « in 180 km » under it when the value is a level. */
        val nextCellLabel: String? = null,
        val nextCellDetail: String? = null,
        /** Notification arrival line: destination name (shortened) and where the figure comes from. */
        val destCellLabel: String? = null,
        /** Trio, first cell: « now » and the source of the level, said once. */
        val trioNowLabel: String? = null,
        /** Trio, arrival cell: « at Royan », or that a charge is needed. */
        val trioDestLabel: String? = null,
        /** Under the trio, once: the levels after now are planned. */
        val trioNote: String? = null,
        /** The step line shared with the notification and Android Auto: « Next charge: Lidl · 155 km · 15 % ». */
        val stepLine: String? = null,
        /** What is left in the tank of a car with an engine, beside its battery if it has one. */
        val fuel: Fuel? = null,
        /** The battery level was lost on the road: no level is shown, now nor ahead, and it is said. */
        val levelLost: Boolean = false,
        /** The next rest area on the driver's side, « Aire de X · 12 km ». */
        val restArea: String? = null,
    ) {
        val hasEnergy: Boolean get() = energy != NavDisplay.EnergyLayout.NONE || fuel != null
    }

    /** « 10 l », then « manuel · 120 km de carburant »; [low] under the reserve kept when advising a refuel. */
    data class Fuel(val liters: String, val detail: String, val low: Boolean)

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
        // A slowdown measured ahead by the state's counting stations lengthens the drive (traffic setting on only).
        val driveS = info.totalTimeInSeconds.toLong() + TrafficCenter.measuredDelaySeconds()
        val summary = NavTripSummary.compute(nowMs, driveS, remainingKm, stops, charging)
            .let { s ->
                val meal = VoltMealStay.ahead(nowMs) ?: return@let s
                s.eating(meal.seconds, meal.point?.let { p -> remainingKm?.let { kmTo(p, it) } } ?: 0.0)
            }
        val live = VoltEnRouteCharge.nextStopArrival
        val unclear = VoltEnRouteCharge.aheadUnknown && live == null
        val unknown = unclear || levelLost(context, summary.stopsAhead, nowMs)
        return if (unknown) summary.withoutLevel() else summary.following(live)
    }

    /** What the panel and the notification say of the level, for Android Auto ([Panel.levelLost]). */
    fun levelLost(context: Context, info: RoutingInfo): Boolean {
        val now = System.currentTimeMillis()
        return summary(context, info, now)?.let { levelLost(context, it.stopsAhead, now) } ?: false
    }

    /**
     * An electric trip whose level is lost on the road: nothing about the battery is told but that. The plan's figures
     * would come back otherwise, better than the last ones known. Not at a charger, where the level now says nothing of
     * the rest, nor on a trip that never had a level.
     */
    private fun levelLost(context: Context, stopsAhead: Int, nowMs: Long): Boolean {
        val driving = RoutingController.get().isNavigating && VoltGarage.selected(context)?.toEnergyProfile() != null
        if (!driving || VoltChargeStore.active(context) != null) return false
        val now = VoltVehicle.snapshot(nowMs = nowMs)
        return if (now.battery == null) stopsAhead > 0 else !now.usable
    }

    /** The panel for [info], or null when the router gives nothing usable yet. */
    @JvmStatic
    fun panel(context: Context, info: RoutingInfo): Panel? {
        val now = System.currentTimeMillis()
        val telemetry = VoltVehicle.shown(nowMs = now)
        val battery = telemetry.battery?.takeIf { telemetry.usable }
        // During a charge the next stop is the one after it: the level now says nothing of it.
        val driving = battery?.takeIf { VoltChargeStore.active(context) == null }
        val summary = summary(context, info, now)?.believable(driving?.socPercent) ?: return null
        val fuel = VoltFuel.level(context)?.let { fuel(context, it, VoltFuel.rangeKm(context)) }
        val shown = if (levelLost(context, summary.stopsAhead, now)) {
            panel(context, summary, null, null, destinationName()).sayingLevelLost(context)
        } else {
            panel(context, summary, battery, destination(info, summary), destinationName())
        }
        val remainingKm = VoltNavBattery.remainingKm(info)
        val restArea = VoltRestAreas.line(context, remainingKm?.let(::corridor), remainingKm)
        return shown.copy(fuel = fuel, restArea = restArea)
    }

    /** « Battery level unknown » where the level was: a figure that just goes away tells the driver nothing. */
    private fun Panel.sayingLevelLost(context: Context): Panel {
        val unknown = context.getString(R.string.volt_nav_soc_unknown)
        val direct = energy != NavDisplay.EnergyLayout.TRIO
        return copy(
            levelLost = true,
            energy = if (direct) NavDisplay.EnergyLayout.SIMPLE else energy,
            socNow = if (direct) unknown else UNKNOWN_FIGURE,
            trioNowLabel = unknown,
        )
    }

    /** Null for a level that nobody can vouch for: nothing is shown rather than a doubtful one. */
    @VisibleForTesting
    internal fun fuel(context: Context, level: Sourced<Double>, rangeKm: Int?): Fuel? {
        if (!level.provenance.usableInCalculations) return null
        // The words of the battery line just above.
        val origin = when (level.provenance) {
            Provenance.MEASURED -> R.string.volt_nav_soc_measured
            Provenance.MANUAL -> R.string.volt_nav_soc_manual
            Provenance.SIMULATED -> R.string.volt_nav_soc_simulated
            else -> R.string.volt_nav_soc_estimated
        }
        return Fuel(
            context.getString(R.string.volt_nav_fuel_liters, level.value.roundToInt()),
            listOfNotNull(
                context.getString(origin),
                rangeKm?.let {
                    context.getString(R.string.volt_nav_fuel_range, it)
                },
            )
                .joinToString(NavDisplay.SEPARATOR),
            low = rangeKm != null && rangeKm <= TripEnergyOutlook.RESERVE_KM,
        )
    }

    /** Wording of [summary]; separate from the route reads so it can be tested without the map engine. */
    @JvmStatic
    @JvmOverloads
    fun panel(
        context: Context,
        summary: NavTripSummary,
        battery: BatteryState?,
        dest: Destination?,
        destName: String? = null,
    ): Panel {
        val times = summary.times
        val chargeNote = chargeNote(context, summary)
        val next = summary.next
        val labels = StepLabels(context)
        val socDest = dest?.socPercent?.let { percent(context, it) }
        val energy = NavDisplay.layout(summary, hasNow = battery != null, hasDest = dest != null)
        return Panel(
            arrivalClock = clock(context, times.arrivalMs),
            totalSeconds = times.totalSeconds,
            chargeNote = chargeNote,
            socNow = battery?.let { percent(context, it.socPercent) },
            socNowSource = battery?.let { context.getString(sourceLabel(it)) },
            socDest = socDest,
            socDestLabel = dest?.let { destLabel(context, it) },
            destLevel = dest?.level ?: VoltNavBattery.Level.NORMAL,
            destPercent = dest?.socPercent,
            nextName = next?.let { it.name ?: context.getString(R.string.volt_nav_next_unnamed) },
            nextDetail = next?.let { NavDisplay.stepDetail(it, labels, full = true) },
            energy = energy,
            strip = NavDisplay.strip(summary),
            nextCellValue = next?.let { nextCellValue(context, it) },
            nextCellLabel = nextCellLabel(next, labels),
            nextCellDetail = nextCellDetail(context, next, labels),
            destCellLabel = dest?.let { destCellLabel(context, it, destName) },
            trioNowLabel = trioNowLabel(context, battery),
            trioDestLabel = trioDestLabel(context, dest, destName),
            trioNote = trioNote(next, dest)?.let { context.getString(it) },
            stepLine = next?.let {
                context.getString(R.string.volt_nav_step_line, NavDisplay.stepLine(it, labels, false))
            },
        )
    }

    private fun chargeNote(context: Context, summary: NavTripSummary): String? = when {
        summary.chargeTimeUnknown -> context.getString(R.string.volt_nav_duration_charge_unknown)

        summary.times.chargeSeconds > 0 -> {
            context.getString(
                if (summary.eats) R.string.volt_meal_nav_stopped else R.string.volt_nav_duration_charge,
                duration(context, summary.times.chargeSeconds),
            )
        }

        else -> null
    }

    private fun nextCellValue(context: Context, next: NextStop): String? =
        next.plannedArrivalSocPercent?.takeIf { it.isFinite() }?.let { percent(context, it) }
            ?: next.km?.takeIf {
                it.isFinite() && it >= 0
            }?.let { context.getString(R.string.volt_nav_next_km, it.roundToInt()) }

    private fun nextCellLabel(next: NextStop?, labels: StepLabels): String? =
        next?.let { it.name?.trim()?.ifEmpty { null } ?: labels.unnamed }

    /** « now · OBD2 »: the source of the level now, said once in the trio. */
    private fun trioNowLabel(context: Context, battery: BatteryState?): String? = battery?.let {
        context.getString(R.string.volt_a451_nav_now) + NavDisplay.SEPARATOR + context.getString(sourceLabel(it))
    }

    /** « in 180 km » under the name, only when the cell shows a level (else the distance is the value). */
    private fun nextCellDetail(context: Context, next: NextStop?, labels: StepLabels): String? {
        if (next?.plannedArrivalSocPercent?.isFinite() != true) return null
        val km = next.km?.takeIf { it.isFinite() && it >= 0 } ?: return null
        return context.getString(R.string.volt_a451_nav_next_in, labels.km(km.roundToInt()))
    }

    private fun trioDestLabel(context: Context, dest: Destination?, name: String?): String? {
        if (dest == null) return null
        if (dest.socPercent == null) return context.getString(withoutFigure(dest))
        return NavDisplay.shorten(name, NavDisplay.DEST_MAX_CHARS)
            ?.let { context.getString(R.string.volt_a451_nav_dest_at, it) }
            ?: context.getString(R.string.volt_nav_trio_dest_unnamed)
    }

    /** Which planned levels the trio shows after « now », said once under it; null when none is planned. */
    private fun trioNote(next: NextStop?, dest: Destination?): Int? {
        val nextPlanned = next?.plannedArrivalSocPercent?.isFinite() == true
        val destPlanned = dest?.socPercent != null && dest.planned
        return when {
            nextPlanned && destPlanned -> R.string.volt_a451_nav_planned_both
            destPlanned -> R.string.volt_a451_nav_planned_dest
            nextPlanned -> R.string.volt_a451_nav_planned_next
            else -> null
        }
    }

    private fun destCellLabel(context: Context, dest: Destination, name: String?): String {
        if (dest.socPercent == null) return context.getString(withoutFigure(dest))
        val shortName = NavDisplay.shorten(name, NavDisplay.DEST_MAX_CHARS)
        val where = shortName?.let { context.getString(R.string.volt_nav_trio_dest, it) }
            ?: context.getString(R.string.volt_nav_trio_dest_unnamed)
        val origin = context.getString(if (dest.planned) R.string.volt_nav_planned else R.string.volt_nav_soc_estimated)
        return where + NavDisplay.SEPARATOR + origin
    }

    /** Step line words, from the app resources. */
    private class StepLabels(private val context: Context) : NavDisplay.StepLabels {
        override val unnamed: String = context.getString(R.string.volt_nav_next_unnamed)

        override fun km(km: Int): String = context.getString(R.string.volt_nav_next_km, km)

        override fun plannedSoc(percent: Int): String = context.getString(R.string.volt_nav_step_soc, percent)

        override fun arrival(epochMs: Long): String =
            context.getString(R.string.volt_nav_next_arrival, clock(context, epochMs))

        override fun charge(seconds: Long): String =
            context.getString(R.string.volt_nav_next_charge, duration(context, seconds))
    }

    private fun withoutFigure(dest: Destination): Int =
        if (dest.unknown) R.string.volt_finhome_state_unknown else R.string.volt_nav_dest_insufficient

    private fun destLabel(context: Context, dest: Destination): String = context.getString(
        when {
            dest.socPercent == null -> withoutFigure(dest)
            dest.planned -> R.string.volt_nav_dest_planned
            else -> R.string.volt_nav_dest_estimated
        },
    )

    /**
     * Battery and next charging stop lines of the notification, with the same provenance and order as the panel:
     * one battery line on a direct trip; with charging ahead, battery now, the step line, then the arrival.
     */
    @JvmStatic
    fun notificationLines(context: Context, panel: Panel): List<String> {
        if (panel.levelLost) {
            return listOfNotNull(context.getString(R.string.volt_nav_soc_unknown), panel.stepLine)
        }
        val now = panel.socNow?.let { context.getString(R.string.volt_notif_battery, it, panel.socNowSource) }
        if (panel.energy == NavDisplay.EnergyLayout.TRIO) {
            val arrival = panel.destCellLabel?.let { label -> listOfNotNull(panel.socDest, label).joinToString(" ") }
            return listOfNotNull(now, panel.stepLine, arrival)
        }
        val battery = when {
            panel.socNow == null -> null

            panel.socDest != null -> context.getString(
                R.string.volt_notif_battery_dest,
                panel.socNow,
                panel.socNowSource,
                panel.socDest,
                panel.socDestLabel,
            )

            else -> now
        }
        return listOfNotNull(battery, panel.stepLine)
    }

    /** Name of the destination, or null when unnamed. */
    @JvmStatic
    fun destinationName(): String? = Framework.nativeGetRoutePoints()
        .firstOrNull { it.mPointType == RouteMarkType.Finish }?.mTitle?.trim()?.takeIf { it.isNotEmpty() }

    /** What the destination is (« Bus stop »), when the search told it and its name does not. */
    fun destinationDetail(): String? = Framework.nativeGetRoutePoints()
        .firstOrNull { it.mPointType == RouteMarkType.Finish }
        ?.let { p -> p.mSubtitle?.trim()?.takeIf { it.isNotEmpty() && it != p.mTitle?.trim() } }

    /** « Vers Abbeville · Ville », null without a destination. */
    @JvmStatic
    fun destinationLine(context: Context): String? = destinationName()?.let {
        listOfNotNull(context.getString(VoltNavRoutes.destinationText(), it), destinationDetail())
            .joinToString(NavDisplay.SEPARATOR)
    }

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
            // Worked out again from the level now while it can be; the plan's own figure never moved on the road.
            if (VoltEnRouteCharge.aheadUnknown) {
                return Destination(null, planned = true, VoltNavBattery.Level.NORMAL, unknown = true)
            }
            val planned = VoltEnRouteCharge.arrivalAfterCharges ?: VoltEnRouteCharge.plannedArrivalPercent
                ?: VoltTripPrep.options.active?.takeIf { it.checked }?.arrivalSocPercent
                ?: VoltTripPrep.lastCheck?.arrivalSocPercent ?: VoltTripPrep.lastPlan?.arrivalSocPercent
            return planned?.let {
                // A stop out of reach on the way: the level after it is no promise, a charge is needed before.
                if (it <= 0) return Destination(null, planned = true, level = VoltNavBattery.Level.ALERT)
                Destination(it, planned = true, level = levelOf(it))
            }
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
        val planned = plannedCharge(p)
        val live = VoltEnRouteCharge.nextStopArrival?.takeIf { it.stopId == stopId(p) }?.percent
        val title = p.mTitle?.removePrefix(ChargingStopMarks.title(""))?.trim()?.takeIf { it.isNotEmpty() }
        return StopAhead(
            name = planned?.stationOnRoute?.station?.let { ChargerNames.readable(it) } ?: title,
            kmAhead = remainingKm?.let { kmTo(p, it) },
            plannedArrivalSocPercent = planned?.arrivalSocPercent,
            chargeSeconds = planned?.let { ChargeStay.seconds(it, live, VoltVehicle.planningProfile()) }
                ?.takeIf { it.isFinite() }?.roundToLong(),
            eats = planned?.meal != null,
            stopId = stopId(p),
        )
    }

    /** The same for a point of the route at each reading, unlike its distance or its name. */
    internal fun stopId(p: RouteMarkData): String = "${p.mLat},${p.mLon}"

    /**
     * The charge planned at [p]: what was worked out after a charge, else as on the trip sheet (the checked TripOption
     * of the route being followed), else the plan.
     */
    internal fun plannedCharge(p: RouteMarkData): ChargeStop? {
        val entry = VoltAutoStops.chargeEntry(p) ?: return null
        return entry.takeIf { it.afterCharge }?.stop ?: entry.stationId?.let { shownStop(it) }?.charge ?: entry.stop
    }

    /** The stop at [stationId] of the shown, checked route of the preparation (what the sheet showed). */
    private fun shownStop(stationId: String): TripStop? = VoltTripPrep.options.active?.takeIf { it.checked }
        ?.stops?.firstOrNull { it.charge.stationOnRoute.station.id == stationId }

    private fun kmTo(p: RouteMarkData, remainingKm: Double): Double? =
        corridor(remainingKm)?.kmAhead(p.mLat, p.mLon, remainingKm)

    private fun corridor(remainingKm: Double): RouteCorridor? = profile.corridor(generation, remainingKm) {
        Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
    }

    private fun listen() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener { generation++ }
    }

    private fun percent(context: Context, soc: Double) =
        context.getString(R.string.volt_nav_soc_value, soc.roundToInt().coerceIn(0, MAX_PERCENT))

    internal fun sourceLabel(battery: BatteryState): Int = when {
        battery.toConfirm -> R.string.volt_nav_soc_to_confirm
        battery.origin == DataOrigin.SIMULATED -> R.string.volt_nav_soc_simulated
        battery.origin == DataOrigin.MANUAL -> R.string.volt_nav_soc_manual
        battery.origin == DataOrigin.ESTIMATED -> R.string.volt_nav_soc_estimated
        else -> R.string.volt_nav_soc_measured
    }

    private fun clock(context: Context, epochMs: Long): String = DateFormat.getTimeFormat(context).format(Date(epochMs))

    private const val SECONDS_PER_MIN = 60L
    private const val MIN_PER_HOUR = 60L
    private const val MAX_PERCENT = 100

    /** In the cell of a level nobody knows any more. */
    private const val UNKNOWN_FIGURE = "?"
}
