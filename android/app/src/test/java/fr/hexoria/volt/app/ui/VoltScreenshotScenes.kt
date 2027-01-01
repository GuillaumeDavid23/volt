package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltChargingFragment
import fr.hexoria.volt.app.VoltObdFragment
import fr.hexoria.volt.app.VoltVehicleFragment
import fr.hexoria.volt.app.alerts.VoltAlertsFragment

/** Screens introduced by the UI 2.0 redesign. */
object VoltScreenshotScenes {
    private fun category(key: String, title: Int): (AppCompatActivity) -> Bitmap =
        { a -> VoltScreenshots.settings(a, key, title) }

    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "09-settings-garage" to category("volt_cat_garage", R.string.volt_cat_garage),
        "10-settings-navigation" to category("volt_cat_navigation", R.string.volt_cat_road),
        "11-settings-voice" to category("volt_cat_voice", R.string.volt_cat_voice),
        "11b-settings-display" to category("volt_cat_display", R.string.volt_cat_map),
        "12-settings-privacy" to category("volt_cat_privacy", R.string.volt_cat_data_privacy),
        "13-settings-about" to category("volt_cat_about", R.string.volt_cat_about_support),
        "13a-settings-advanced" to category("volt_cat_advanced", R.string.volt_advanced_title),
        "13b-advanced-guidance" to category("volt_adv_guidance", R.string.volt_adv_guidance),
        "13c-advanced-map" to category("volt_adv_map", R.string.volt_adv_map),
        "13d-advanced-downloads" to category("volt_adv_downloads", R.string.volt_adv_downloads),
        "13e-advanced-phone" to category("volt_adv_phone", R.string.volt_adv_phone),
        "13f-advanced-trying" to category("volt_adv_trying", R.string.volt_advanced_trying),
        "13g-alerts" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_alerts_title, VoltAlertsFragment()) },
        "14-vehicle" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_vehicle_title, VoltVehicleFragment()) },
        "15-obd" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_obd_title, VoltObdFragment()) },
        "16-charging" to { a ->
            VoltScreenshots.fragmentScreen(a, R.string.volt_charging_title, VoltChargingFragment())
        },
        "17-about" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_cat_about, VoltAboutFragment()) },
    )
}
