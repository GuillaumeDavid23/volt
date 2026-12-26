package fr.hexoria.volt.app.alerts

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.app.voice.textLocale
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.AlertKind
import fr.hexoria.volt.ev.alerts.DrivingAlert
import fr.hexoria.volt.ev.notification.EvValueLabel
import kotlin.math.roundToInt

/** Wording of driving alerts, shared by the notification and the voice so both say the same thing. */
object DrivingAlertText {
    fun title(context: Context, alert: DrivingAlert): String {
        val toStop = alert.stationName != null
        val res = when (alert.kind) {
            AlertKind.BATTERY_CRITICAL -> R.string.volt_alert_battery_critical

            AlertKind.BATTERY_LOW -> R.string.volt_alert_battery_low

            AlertKind.CHARGE_NEEDED ->
                if (toStop) R.string.volt_alert_stop_out_of_reach else R.string.volt_alert_charge_needed

            AlertKind.CHARGE_RECOMMENDED ->
                if (toStop) R.string.volt_alert_stop_tight else R.string.volt_alert_charge_recommended

            AlertKind.CHARGE_ADVISED ->
                if (toStop) R.string.volt_alert_stop_tight else R.string.volt_alert_charge_advised

            AlertKind.TELEMETRY_LOST -> R.string.volt_alert_telemetry_lost

            AlertKind.CHARGER_AHEAD -> R.string.volt_alert_charger_ahead

            AlertKind.ARRIVED -> R.string.volt_alert_arrived
        }
        return simulatedTag(context, alert) + context.getString(res)
    }

    /** Detail line; every battery figure says whether it is measured or estimated. */
    fun text(context: Context, alert: DrivingAlert): String? = when (alert.kind) {
        AlertKind.BATTERY_CRITICAL, AlertKind.BATTERY_LOW, AlertKind.ARRIVED ->
            alert.socPercent?.let { context.getString(R.string.volt_alert_battery_now, figure(context, alert, it)) }

        AlertKind.CHARGE_NEEDED, AlertKind.CHARGE_RECOMMENDED, AlertKind.CHARGE_ADVISED -> alert.socPercent?.let {
            val value = figure(context, alert, it)
            val stop = alert.stationName
            if (stop == null) {
                context.getString(R.string.volt_alert_arrival_soc, value)
            } else {
                context.getString(R.string.volt_alert_stop_soc, stop, value)
            }
        }

        AlertKind.TELEMETRY_LOST -> context.getString(R.string.volt_alert_telemetry_lost_text)

        AlertKind.CHARGER_AHEAD -> alert.stationName?.let { name ->
            val km = alert.distanceKm?.let { String.format(context.textLocale(), "%.1f", it) }
            if (km == null) name else context.getString(R.string.volt_alert_charger_ahead_text, name, km)
        }
    }

    fun spoken(context: Context, alert: DrivingAlert): String =
        listOfNotNull(title(context, alert), text(context, alert)).joinToString(". ")

    private fun figure(context: Context, alert: DrivingAlert, soc: Double): String {
        val value = if (soc < 0) VoltVehicle.percent(soc) else "${soc.roundToInt()} %"
        return when (alert.label) {
            EvValueLabel.ESTIMATED, EvValueLabel.SIMULATED -> context.getString(R.string.volt_alert_estimated, value)
            else -> context.getString(R.string.volt_alert_measured, value)
        }
    }

    private fun simulatedTag(context: Context, alert: DrivingAlert): String =
        if (alert.label == EvValueLabel.SIMULATED) context.getString(R.string.volt_alert_simulated_tag) else ""
}
