package fr.hexoria.volt.app.ui

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNavBattery

/**
 * Battery line of the route planning panel. It reuses the navigation panel's wording and colors
 * (VoltNavBattery) so that planning, guidance and the notification never disagree.
 */
object VoltRouteSummary {
    /** Same pace as the navigation panel: a new or expired battery reading shows up without rebuilding the route. */
    private const val REFRESH_MS = 15_000L

    /** [anchor] is any view of the planning panel; null [info] hides the line. */
    @JvmStatic
    fun bind(anchor: View, info: RoutingInfo?) {
        val row = anchor.rootView.findViewById<View>(R.id.volt_route_ev) ?: return
        (row.getTag(R.id.volt_route_ev) as? Runnable)?.let(row::removeCallbacks)
        row.setTag(R.id.volt_route_ev, null)
        val controller = RoutingController.get()
        if (info != null && controller.isPlanning) {
            val refresh = Runnable { if (RoutingController.get().isPlanning) bind(anchor, info) }
            row.setTag(R.id.volt_route_ev, refresh)
            row.postDelayed(refresh, REFRESH_MS)
        }
        val carPlanning = info != null && controller.isPlanning && controller.isVehicleRouterType &&
            !controller.isFollowingTrack
        VoltRouteVehicle.bind(anchor, carPlanning)
        VoltRouteCost.bind(anchor, carPlanning)
        val ctx = anchor.context
        val arrival = info?.takeIf { controller.isVehicleRouterType && !controller.isFollowingTrack }
            ?.let { VoltNavBattery.arrivalLine(ctx, it) }
        val line = arrival ?: departurePrompt(anchor, carPlanning)
        row.isVisible = line != null
        if (line == null) return
        row.setOnClickListener {
            if (RoutingController.get().isPlanning) VoltBatteryPicker.show(ctx) { bind(anchor, info) }
        }
        bindDeparture(row, arrival != null)
        draw(row, line)
    }

    /** An electric vehicle without a usable level: ask for it here rather than hide the battery. */
    private fun departurePrompt(anchor: View, carPlanning: Boolean): VoltNavBattery.Line? {
        val ctx = anchor.context
        if (!carPlanning || VoltGarage.selected(ctx)?.toEnergyProfile() == null) return null
        return VoltNavBattery.Line(ctx.getString(R.string.volt_route_departure_missing), VoltNavBattery.Level.WARNING)
    }

    /** « Départ : 62 % · saisie par vous · il y a 3 min · touchez pour corriger ». */
    private fun bindDeparture(row: View, known: Boolean) {
        val ctx = row.context
        row.findViewById<TextView>(R.id.volt_route_ev_departure).apply {
            val now = VoltBatteryUi.provenanceLines(ctx).firstOrNull()?.takeIf { known }
            isVisible = now != null
            text = now?.let { ctx.getString(R.string.volt_route_departure, it) }
        }
    }

    private fun draw(row: View, line: VoltNavBattery.Line) {
        val ctx = row.context
        val look = VoltNavBattery.look(line.level)
        row.setBackgroundResource(look.background)
        ImageViewCompat.setImageTintList(
            row.findViewById<ImageView>(R.id.volt_route_ev_icon),
            ContextCompat.getColorStateList(ctx, look.icon),
        )
        row.findViewById<TextView>(R.id.volt_route_ev_battery).apply {
            text = line.text
            setTextColor(ContextCompat.getColor(ctx, look.text))
        }
        val stops = VoltNavBattery.chargingStopsAheadCount()
        row.findViewById<TextView>(R.id.volt_route_ev_stops).apply {
            isVisible = stops > 0
            text = ctx.resources.getQuantityString(R.plurals.volt_route_charging_stops, stops, stops)
        }
    }
}
