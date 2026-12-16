package fr.hexoria.volt.app.ui

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity

/**
 * Vehicle line of the route planning panel: which garage vehicle the trip's estimates use, changed in one tap.
 * A change rebuilds the planned route, so range, charging stops and costs follow the new vehicle.
 */
object VoltRouteVehicle {
    /** [anchor] is any view of the planning panel; [show] is false outside a car route being planned. */
    @JvmStatic
    fun bind(anchor: View, show: Boolean) {
        val row = anchor.rootView.findViewById<View>(R.id.volt_route_vehicle) ?: return
        val ctx = anchor.context
        val garage = VoltGarage.get(ctx)
        val vehicle = garage.selected
        row.isVisible = show && vehicle != null
        if (vehicle == null) return
        row.findViewById<TextView>(R.id.volt_route_vehicle_name).text = vehicle.name
        row.contentDescription = ctx.getString(R.string.volt_route_vehicle_content_description, vehicle.name)
        row.setOnClickListener { choose(anchor) }
    }

    private fun choose(anchor: View) {
        val ctx = anchor.context
        val garage = VoltGarage.get(ctx)
        val names = garage.vehicles.map { it.name } + ctx.getString(R.string.volt_route_vehicle_manage)
        val checked = garage.vehicles.indexOfFirst { it.id == garage.selectedId }
        AlertDialog.Builder(ctx)
            .setTitle(R.string.volt_route_vehicle_choose)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                if (which >= garage.vehicles.size) {
                    ctx.startActivity(VoltGarageActivity.intent(ctx))
                    return@setSingleChoiceItems
                }
                val id = garage.vehicles[which].id
                if (id == garage.selectedId) return@setSingleChoiceItems
                // Planning only (the row is hidden during guidance): no confirmation needed.
                VoltGarage.update(ctx) { it.select(id) }
                bind(anchor, true)
                RoutingController.get().onRoutingOptionsChanged()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
