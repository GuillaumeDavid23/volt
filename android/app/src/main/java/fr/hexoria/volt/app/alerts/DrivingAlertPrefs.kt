package fr.hexoria.volt.app.alerts

import android.content.Context
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import fr.hexoria.volt.ev.alerts.AlertPreferences

/** Driving alert settings (res/xml/volt_prefs_alerts.xml). Defaults come from [AlertPreferences]: all off. */
object DrivingAlertPrefs {
    const val KEY_ENABLED = "volt_alerts_enabled"
    const val KEY_BATTERY = "volt_alerts_battery"
    const val KEY_CHARGE = "volt_alerts_charge_needed"
    const val KEY_RESERVE = "volt_alerts_reserve"
    const val KEY_TELEMETRY = "volt_alerts_telemetry"
    const val KEY_CHARGER_AHEAD = "volt_alerts_charger_ahead"
    const val KEY_ARRIVAL = "volt_alerts_arrival"
    const val KEY_VOICE = "volt_alerts_voice"

    private val DEFAULTS = AlertPreferences()

    fun load(context: Context): AlertPreferences {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val reserve = prefs.getString(KEY_RESERVE, null)?.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
        return AlertPreferences(
            enabled = prefs.getBoolean(KEY_ENABLED, DEFAULTS.enabled),
            battery = prefs.getBoolean(KEY_BATTERY, DEFAULTS.battery),
            charge = prefs.getBoolean(KEY_CHARGE, DEFAULTS.charge),
            telemetryLost = prefs.getBoolean(KEY_TELEMETRY, DEFAULTS.telemetryLost),
            chargerAhead = prefs.getBoolean(KEY_CHARGER_AHEAD, DEFAULTS.chargerAhead),
            arrival = prefs.getBoolean(KEY_ARRIVAL, DEFAULTS.arrival),
            voice = prefs.getBoolean(KEY_VOICE, DEFAULTS.voice),
            reservePercent = reserve ?: DEFAULTS.reservePercent,
            // Simulator data may only drive alerts in debug builds, always tagged as simulated.
            allowSimulated = BuildConfig.DEBUG,
        )
    }
}
