package fr.hexoria.volt.app.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.downloader.DownloaderActivity
import fr.hexoria.volt.app.VehicleAppearanceActivity
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.alerts.VoltAlertsActivity
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.voice.VoiceSettingsActivity

/** Wires the VoltNav rows of the settings hub (res/xml/prefs_main.xml) to their screens. */
object VoltSettings {
    @JvmStatic
    fun bind(fragment: PreferenceFragmentCompat) {
        val context = fragment.requireContext()
        val intents = mapOf(
            "volt_vehicle" to VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.VEHICLE),
            "volt_obd" to VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.OBD),
            "volt_charging" to VoltVehicleActivity.intent(context, VoltVehicleActivity.Section.CHARGING),
            "volt_nav_appearance" to Intent(context, VehicleAppearanceActivity::class.java),
            "volt_nav_voice" to Intent(context, VoiceSettingsActivity::class.java),
            "volt_nav_alerts" to Intent(context, VoltAlertsActivity::class.java),
            "volt_about" to Intent(context, VoltAboutActivity::class.java),
            "volt_nearby_maps" to VoltNearbyMapsActivity.intent(context),
            "volt_manage_maps" to Intent(context, DownloaderActivity::class.java),
            "volt_system_notifications" to notificationSettings(context.packageName),
        )
        intents.forEach { (key, intent) ->
            fragment.findPreference<androidx.preference.Preference>(key)?.intent = intent
        }
    }

    private fun notificationSettings(packageName: String): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", packageName, null),
            )
        }
}
