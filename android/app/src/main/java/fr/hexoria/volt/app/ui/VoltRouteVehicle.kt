package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.ev.routing.RouteStop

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
        row.findViewById<TextView>(R.id.volt_route_vehicle_name).text = vehicle.nameOnScreen
        row.contentDescription = ctx.getString(R.string.volt_route_vehicle_content_description, vehicle.name)
        row.setOnClickListener { choose(ctx) { bind(anchor, true) } }
    }

    private var askedFor: RouteStop? = null

    /** Call once at app start: asks for the vehicle at each new destination when the driver wants it. */
    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        RoutingController.get().addRouteBuiltListener { askIfWanted(app) }
    }

    private fun askIfWanted(app: Context) {
        val controller = RoutingController.get()
        val garage = VoltGarage.get(app)
        if (!garage.askBeforeEachTrip || garage.vehicles.size < 2) return
        if (!controller.isPlanning || !controller.isVehicleRouterType || controller.isFollowingTrack) return
        val finish =
            Framework.nativeGetRoutePoints().lastOrNull()?.let { RouteStop(it.mLat, it.mLon, intermediate = false) }
                ?: return
        if (askedFor?.sameAs(finish) == true) return
        askedFor = finish
        val activity = MwmApplication.from(app).topActivity ?: return
        choose(activity) {}
    }

    private fun choose(ctx: Context, onChanged: () -> Unit) {
        val garage = VoltGarage.get(ctx)
        val names = garage.vehicles.map { it.name } + ctx.getString(R.string.volt_route_vehicle_manage)
        val checked = garage.vehicles.indexOfFirst { it.id == garage.selectedId }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_route_vehicle_choose)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                if (which >= garage.vehicles.size) {
                    ctx.startActivity(VoltGarageActivity.intent(ctx))
                    return@setSingleChoiceItems
                }
                val id = garage.vehicles[which].id
                if (id == garage.selectedId) return@setSingleChoiceItems
                // Planning only (the row is hidden during guidance): no confirmation needed. The garage plans again.
                VoltVehicleSwitch.ask(ctx) {
                    VoltGarage.update(ctx) { it.select(id) }
                    onChanged()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
