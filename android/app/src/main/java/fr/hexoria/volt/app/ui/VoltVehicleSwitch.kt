package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import java.lang.ref.WeakReference

/**
 * Choosing another vehicle, from the home screen, the preparation or the garage. The windows come back on a screen made
 * again (night, turned phone), so what shows the vehicle is refreshed by [refresh], not by the screen that asked.
 */
internal object VoltVehicleSwitch {
    private val views = mutableListOf<WeakReference<View>>()

    /** [refresh] draws [view] again when the vehicle or its level changes, as long as it is on a screen. */
    fun follow(view: View, refresh: () -> Unit) {
        view.setTag(R.id.volt_vehicle_refresh, refresh)
        views.removeAll { it.get() == null || it.get() === view }
        views += WeakReference(view)
    }

    fun refresh() = views.mapNotNull { it.get() }.filter { it.isAttachedToWindow }.forEach {
        @Suppress("UNCHECKED_CAST")
        (it.getTag(R.id.volt_vehicle_refresh) as () -> Unit).invoke()
    }

    /** The vehicles of the garage, the active one ticked, then the garage itself. */
    fun choose(context: Context, title: Int) {
        val garage = VoltGarage.get(context)
        val names = garage.vehicles.map { it.name } + context.getString(R.string.volt_route_vehicle_manage)
        val checked = garage.vehicles.indexOfFirst { it.id == garage.selectedId }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                val id = garage.vehicles.getOrNull(which)?.id
                if (id == null) {
                    context.startActivity(VoltGarageActivity.intent(context))
                } else if (id != garage.selectedId) {
                    // The garage drops the level typed for the previous vehicle and plans again.
                    ask(context) { VoltGarage.update(context) { it.select(id) } }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        VoltTurnedForm.again(dialog) { choose(it, title) }
    }

    /** Runs [change] at once without an open charge, else once the driver accepted to end it. */
    fun ask(context: Context, change: () -> Unit) {
        if (VoltChargeStore.active(context) == null) return apply(change)
        val name = VoltGarage.selected(context)?.name ?: context.getString(R.string.volt_vehicle_unconfigured)
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.volt_charge_switch_title)
            .setMessage(context.getString(R.string.volt_charge_switch_text, name))
            .setPositiveButton(R.string.volt_charge_switch_confirm) { _, _ -> apply(change) }
            .setNegativeButton(R.string.cancel, null)
            .show()
        VoltTurnedForm.again(dialog) { ask(it, change) }
    }

    private fun apply(change: () -> Unit) {
        change()
        refresh()
    }
}
