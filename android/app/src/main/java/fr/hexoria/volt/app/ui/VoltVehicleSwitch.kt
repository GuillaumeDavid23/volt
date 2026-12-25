package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltGarage

/** Selecting another vehicle ends the charge of the one plugged in: the driver decides first. */
internal object VoltVehicleSwitch {
    /** Runs [change] at once without an open charge, else once the driver accepted to end it. */
    fun ask(context: Context, change: () -> Unit) {
        if (VoltChargeStore.active(context) == null) return change()
        val name = VoltGarage.selected(context)?.name ?: context.getString(R.string.volt_vehicle_unconfigured)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.volt_charge_switch_title)
            .setMessage(context.getString(R.string.volt_charge_switch_text, name))
            .setPositiveButton(R.string.volt_charge_switch_confirm) { _, _ -> change() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
