package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.app.obd.ObdStatusUi
import fr.hexoria.volt.app.ui.uiLocale
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VehicleTelemetry
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.obd.ObdLinkState
import fr.hexoria.volt.ev.ui.HumanTime
import fr.hexoria.volt.ev.ui.LevelState
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

/**
 * Shared battery wording for the vehicle screen and the OBD lab: where the level comes from, how old it is and
 * whether navigation may use it. Kept apart from the screens so any layout (current or UI 2.0) calls the same code.
 */
object VoltBatteryUi {
    /** Lines such as "62 % · Measured by OBD2 · just now", then how navigation uses it. Empty without any reading. */
    @JvmStatic
    fun provenanceLines(context: Context, nowMs: Long = System.currentTimeMillis()): List<String> {
        // One snapshot: the line and the status below describe the same reading.
        val telemetry = VoltVehicle.snapshot(nowMs = nowMs)
        val status = telemetry.status
        val battery = telemetry.battery
        val lines = mutableListOf<String>()
        levelLine(context, telemetry)?.let { lines += it }
        toConfirmDetail(context, telemetry)?.let { lines += it }
        lines += context.getString(
            when (status) {
                TelemetryStatus.NO_SOURCE -> R.string.volt_obd_lab_nav_none
                TelemetryStatus.WAITING -> R.string.volt_obd_lab_nav_waiting
                TelemetryStatus.LIVE_MEASURED -> R.string.volt_obd_lab_nav_measured
                TelemetryStatus.LIVE_SIMULATED -> R.string.volt_obd_lab_nav_simulated
                TelemetryStatus.MANUAL -> R.string.volt_battery_nav_manual
                TelemetryStatus.ESTIMATED -> R.string.volt_battery_nav_estimated
                TelemetryStatus.STALE -> R.string.volt_obd_lab_nav_stale
            },
        )
        telemetry.uncertaintyPoints?.let {
            lines +=
                context.getString(
                    R.string.volt_battery_uncertainty,
                    it.roundToInt().coerceIn(1, fr.hexoria.volt.ev.SocEstimator.MAX_REPORTED_POINTS.toInt()),
                )
        }
        if (obdWaitsForApproval()) lines += context.getString(R.string.volt_battery_obd_not_approved)
        return lines
    }

    /**
     * One short line for the vehicle dashboard, the garage and the trip preparation: the state of the level and when it
     * was read, « Entered manually · 15 min ago », the same words as the home card. An estimate adds its uncertainty;
     * a measure waiting for the driver's approval says so.
     */
    @JvmStatic
    fun shortProvenance(context: Context, nowMs: Long = System.currentTimeMillis()): String {
        val telemetry = VoltVehicle.snapshot(nowMs = nowMs)
        val lines = mutableListOf(stateLine(context, telemetry))
        telemetry.uncertaintyPoints?.takeIf { telemetry.status == TelemetryStatus.ESTIMATED }?.let {
            lines += context.getString(
                R.string.volt_battery_uncertainty,
                it.roundToInt().coerceIn(1, fr.hexoria.volt.ev.SocEstimator.MAX_REPORTED_POINTS.toInt()),
            )
        }
        if (obdWaitsForApproval()) lines += context.getString(R.string.volt_battery_obd_not_approved)
        obdIndicator(context)?.let { lines += it }
        return lines.joinToString("\n")
    }

    /**
     * Discreet adapter state under the level, only when the saved adapter is not delivering live values (connected
     * says nothing new; paused is normal in the background). Never a dialog or a notification.
     */
    @JvmStatic
    fun obdIndicator(context: Context): String? {
        val obd = VoltSetup.obdProvider ?: return null
        if (VoltSetup.simulator != null) return null
        val state = obd.linkState
        if (state == ObdLinkState.CONNECTED || state == ObdLinkState.PAUSED) return null
        return context.getString(R.string.volt_obd_link_indicator, context.getString(ObdStatusUi.title(state)))
    }

    /** The state of the level, one mapping for every screen ([LevelState]). */
    @JvmStatic
    fun stateLabel(state: LevelState): Int = when (state) {
        LevelState.MEASURED_OBD2 -> R.string.volt_finhome_state_obd
        LevelState.MEASURED_CAR -> R.string.volt_finhome_state_car
        LevelState.MANUAL -> R.string.volt_finhome_state_manual
        LevelState.ESTIMATED -> R.string.volt_finhome_state_estimated
        LevelState.SIMULATED -> R.string.volt_finhome_state_simulated
        LevelState.OLD_TO_CONFIRM -> R.string.volt_finhome_state_old
        LevelState.UNKNOWN -> R.string.volt_finhome_state_unknown
    }

    /**
     * « OBD2 live », « Entered 5 min ago », « Estimated from the level of 10:06 », « To confirm » or « Unknown ».
     * The time is the one of the reading the level comes from ([BatteryState.sourceTimeMs]), never the time a cache
     * was read again. Why a level is to confirm, and since when, is in [provenanceLines].
     */
    @JvmStatic
    fun stateLine(context: Context, telemetry: VehicleTelemetry): String {
        val state = LevelState.of(telemetry.battery, telemetry.status)
        val battery = telemetry.battery ?: return context.getString(stateLabel(state))
        val sourceWhen = whenText(context, battery.sourceTimeMs, telemetry.atMs)
        return when (state) {
            LevelState.MANUAL -> context.getString(R.string.volt_finhome_manual_when, sourceWhen)

            LevelState.ESTIMATED -> context.getString(R.string.volt_finhome_estimated_when, sourceWhen)

            LevelState.MEASURED_CAR -> context.getString(
                R.string.volt_finhome_state_when,
                context.getString(stateLabel(state)),
                sourceWhen,
            )

            else -> context.getString(stateLabel(state))
        }
    }

    /** « Last known level: Entered manually, yesterday at 10:06. Too old or too uncertain for calculations. » */
    @JvmStatic
    fun toConfirmDetail(context: Context, telemetry: VehicleTelemetry): String? {
        val battery = telemetry.battery ?: return null
        if (LevelState.of(battery, telemetry.status) != LevelState.OLD_TO_CONFIRM || telemetry.usable) return null
        return context.getString(
            R.string.volt_battery_to_confirm_detail,
            context.getString(originLabel(battery.origin)),
            whenText(context, battery.sourceTimeMs, telemetry.atMs),
        )
    }

    /** « 62 % · Entered manually · 15 min ago », or null without a level. */
    @JvmStatic
    fun levelLine(context: Context, telemetry: VehicleTelemetry): String? {
        val battery = telemetry.battery ?: return null
        return context.getString(
            R.string.volt_finhome_level_line,
            battery.socPercent.roundToInt(),
            stateLine(context, telemetry),
        )
    }

    /** « just now », « 15 min ago », « today at 10:06 », « yesterday at 10:06 », « on December 16 at 10:06 ». */
    @JvmStatic
    fun whenText(context: Context, atMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        val time = android.text.format.DateFormat.getTimeFormat(context).format(Date(atMs))
        return when (val form = HumanTime.of(atMs, nowMs, zone)) {
            HumanTime.JustNow -> context.getString(R.string.volt_finhome_when_now)

            is HumanTime.MinutesAgo -> context.getString(R.string.volt_finhome_when_min, form.minutes)

            is HumanTime.Today -> context.getString(R.string.volt_finhome_when_today, time)

            is HumanTime.Yesterday -> context.getString(R.string.volt_finhome_when_yesterday, time)

            is HumanTime.OnDate -> {
                val locale = uiLocale(context)
                val skeleton = if (form.otherYear) "dMMMMyyyy" else "dMMMM"
                val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton)
                val day = java.text.SimpleDateFormat(pattern, locale).format(Date(atMs))
                context.getString(R.string.volt_finhome_when_date, day, time)
            }
        }
    }

    private fun obdWaitsForApproval(): Boolean {
        val obd = VoltSetup.obdProvider ?: return false
        return obd.profile.navigationSocConfidence != null && !obd.navigationApproved && VoltSetup.simulator == null &&
            obd.readings.isNotEmpty()
    }

    /** State of a fresh level by its origin, for a level already known to be usable. */
    @JvmStatic
    fun originLabel(origin: DataOrigin): Int = when (origin) {
        DataOrigin.MEASURED -> R.string.volt_level_origin_obd
        else -> stateLabel(LevelState.fresh(origin))
    }

    /** A duration such as a link uptime: « 14 s », « 12 min », « 3 h », « 2 days », never « 1680 min ». */
    fun age(context: Context, ageMs: Long): String {
        val s = (ageMs / MS_PER_S).coerceAtLeast(0)
        val min = s / SECONDS_PER_MIN
        return when {
            s < SECONDS_PER_MIN -> context.getString(R.string.volt_age_seconds, s.toInt())
            min < MINUTES_PER_HOUR -> context.getString(R.string.volt_age_minutes, min.toInt())
            min < 2 * MINUTES_PER_DAY -> context.getString(R.string.volt_age_h, (min / MINUTES_PER_HOUR).toInt())
            else -> context.getString(R.string.volt_age_days, (min / MINUTES_PER_DAY).toInt())
        }
    }

    /** Asks for the level shown on the dashboard. Called from any screen. */
    @JvmStatic
    fun askManualLevel(context: Context, onDone: () -> Unit = {}) =
        fr.hexoria.volt.app.ui.VoltBatteryPicker.show(context) { onDone() }

    private const val MS_PER_S = 1000L
    private const val SECONDS_PER_MIN = 60L
    private const val MINUTES_PER_HOUR = 60L
    private const val MINUTES_PER_DAY = 24 * 60L
}
