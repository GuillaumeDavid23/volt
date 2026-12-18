package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/**
 * Shared battery wording for the vehicle screen and the OBD lab: where the level comes from, how old it is and
 * whether navigation may use it. Kept apart from the screens so any layout (current or UI 2.0) calls the same code.
 */
object VoltBatteryUi {
    /** Lines such as "62 % · OBD2 measure · 14 s ago · used by navigation". Empty without any reading. */
    @JvmStatic
    fun provenanceLines(context: Context, nowMs: Long = System.currentTimeMillis()): List<String> {
        // One snapshot: the line and the status below describe the same reading.
        val telemetry = VoltVehicle.snapshot(nowMs = nowMs)
        val status = telemetry.status
        val battery = telemetry.battery
        val lines = mutableListOf<String>()
        if (battery != null) {
            lines += context.getString(
                R.string.volt_battery_line,
                battery.socPercent.roundToInt(),
                context.getString(sourceLabel(battery)),
                age(context, battery.ageMs(nowMs)),
            )
        }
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
     * One short line for the vehicle dashboard: where the live level comes from and its age, or, when it is not
     * live (typed, estimated, stale, waiting), the sentence that says so. The level itself is shown next to it.
     */
    @JvmStatic
    fun shortProvenance(context: Context, nowMs: Long = System.currentTimeMillis()): String {
        val telemetry = VoltVehicle.snapshot(nowMs = nowMs)
        val battery = telemetry.battery
        val live =
            telemetry.status == TelemetryStatus.LIVE_MEASURED || telemetry.status == TelemetryStatus.LIVE_SIMULATED
        if (battery != null && live) {
            return context.getString(sourceLabel(battery)) + " · " + age(context, battery.ageMs(nowMs))
        }
        return provenanceLines(context, nowMs).drop(if (battery != null) 1 else 0).joinToString("\n")
    }

    private fun obdWaitsForApproval(): Boolean {
        val obd = VoltSetup.obdProvider ?: return false
        return !obd.navigationApproved && VoltSetup.simulator == null && obd.readings.isNotEmpty()
    }

    private fun sourceLabel(battery: BatteryState): Int = when {
        battery.origin == DataOrigin.SIMULATED -> R.string.volt_battery_source_sim

        battery.origin == DataOrigin.MANUAL -> R.string.volt_battery_source_manual

        battery.origin == DataOrigin.ESTIMATED -> R.string.volt_battery_source_estimated

        battery.source == TelemetrySource.OBD2 && battery.trust == DataTrust.APPROVED_BY_DRIVER ->
            R.string.volt_battery_source_obd_approved

        battery.source == TelemetrySource.OBD2 -> R.string.volt_battery_source_obd

        else -> R.string.volt_battery_source_other
    }

    /** Short provenance of a level by its origin (measured, typed, estimated, simulated). */
    @JvmStatic
    fun originLabel(origin: DataOrigin): Int = when (origin) {
        DataOrigin.SIMULATED -> R.string.volt_battery_source_sim
        DataOrigin.MANUAL -> R.string.volt_battery_source_manual
        DataOrigin.ESTIMATED -> R.string.volt_battery_source_estimated
        DataOrigin.MEASURED -> R.string.volt_battery_source_obd
    }

    fun age(context: Context, ageMs: Long): String {
        val s = (ageMs / MS_PER_S).coerceAtLeast(0)
        return if (s < SECONDS_PER_MIN) {
            context.getString(R.string.volt_age_seconds, s.toInt())
        } else {
            context.getString(R.string.volt_age_minutes, (s / SECONDS_PER_MIN).toInt())
        }
    }

    /** Asks for the level shown on the dashboard. Called from any screen. */
    @JvmStatic
    fun askManualLevel(context: Context, onDone: () -> Unit = {}) =
        fr.hexoria.volt.app.ui.VoltBatteryPicker.show(context) { onDone() }

    private const val MS_PER_S = 1000L
    private const val SECONDS_PER_MIN = 60L
}
