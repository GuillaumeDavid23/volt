package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltChargingFragment
import fr.hexoria.volt.app.VoltObdFragment
import fr.hexoria.volt.app.VoltVehicleFragment

/** Screens introduced by the UI 2.0 redesign. */
object VoltScreenshotScenes {
    private fun category(key: String, title: Int): (AppCompatActivity) -> Bitmap =
        { a -> VoltScreenshots.settings(a, key, title) }

    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "09-settings-garage" to category("volt_cat_garage", R.string.volt_cat_garage),
        "10-settings-navigation" to category("volt_cat_navigation", R.string.volt_cat_navigation_voice),
        "10b-settings-advanced" to category("volt_cat_advanced", R.string.volt_advanced_title),
        "11-settings-display" to category("volt_cat_display", R.string.volt_cat_maps_display),
        "12-settings-privacy" to category("volt_cat_privacy", R.string.volt_cat_data_privacy),
        "13-settings-charging" to category("volt_cat_charging", R.string.volt_cat_charging_costs),
        "13b-settings-about" to category("volt_cat_about", R.string.volt_cat_about_support),
        "14-vehicle" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_vehicle_title, VoltVehicleFragment()) },
        "15-obd" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_obd_title, VoltObdFragment()) },
        "16-charging" to { a ->
            VoltScreenshots.fragmentScreen(a, R.string.volt_charging_title, VoltChargingFragment())
        },
        "17-about" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_cat_about, VoltAboutFragment()) },
    )
}
