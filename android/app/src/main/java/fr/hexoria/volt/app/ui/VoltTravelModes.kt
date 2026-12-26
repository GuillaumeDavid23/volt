package fr.hexoria.volt.app.ui

import android.app.Activity
import android.view.View
import androidx.appcompat.app.AlertDialog
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** « Options » of a car trip: the route settings, then the other travel modes, which the panel no longer shows. */
object VoltTravelModes {
    private val MODES = listOf(
        R.id.pedestrian to R.string.routing_options_walking,
        R.id.bicycle to R.string.routing_options_cycling,
        R.id.transit to R.string.volt_travel_transit,
        R.id.ruler to R.string.volt_travel_ruler,
    )

    /** A mode is chosen through its own button of [picker], so that it takes the same path as before. */
    @JvmStatic
    fun open(activity: Activity, picker: View, openSettings: Runnable): AlertDialog {
        val labels = listOf(R.string.driving_options_title) + MODES.map { it.second }
        return MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
            .setTitle(R.string.volt_travel_options)
            .setItems(labels.map(activity::getString).toTypedArray()) { _, which ->
                if (which == 0) {
                    openSettings.run()
                } else {
                    picker.findViewById<View>(MODES[which - 1].first).performClick()
                }
            }
            .show()
    }
}
