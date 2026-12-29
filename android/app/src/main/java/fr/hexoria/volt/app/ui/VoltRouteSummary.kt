package fr.hexoria.volt.app.ui

import android.content.Context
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
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltMealStay
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltTripQuestions
import fr.hexoria.volt.app.smart.VoltSmartPanel
import fr.hexoria.volt.app.traffic.VoltRouteClosures
import fr.hexoria.volt.ev.VoltVehicle

/**
 * Battery line of the route planning panel. It reuses the navigation panel's wording and colors
 * (VoltNavBattery) so that planning, guidance and the notification never disagree.
 */
object VoltRouteSummary {
    /** Same pace as the navigation panel: a new or expired battery reading shows up without rebuilding the route. */
    private const val REFRESH_MS = 15_000L
    private const val MS_PER_S = 1000L

    /** [anchor] is any view of the planning panel; null [info] hides the line. */
    @JvmStatic
    fun bind(anchor: View, info: RoutingInfo?) {
        val row = anchor.rootView.findViewById<View>(R.id.volt_route_ev) ?: return
        (row.getTag(R.id.volt_route_ev) as? Runnable)?.let(row::removeCallbacks)
        row.setTag(R.id.volt_route_ev, null)
        val controller = RoutingController.get()
        scheduleRefresh(row, anchor, info)
        val carPlanning = info != null && controller.isPlanning && controller.isVehicleRouterType &&
            !controller.isFollowingTrack
        VoltRouteVehicle.bind(anchor, carPlanning)
        val ctx = anchor.context
        // Electric trip: the trip sheet carries the total, the arrival level, the costs and the departure level (in
        // its timeline); the time line, the battery row and the cost row would only repeat them.
        val panel = VoltTripPanel.bind(anchor, info?.takeIf { carPlanning })
        VoltRouteCost.bind(anchor, carPlanning && !panel)
        VoltRouteClosures.bind(anchor, carPlanning)
        bindDepartureTime(anchor, carPlanning && !panel)
        bindMeal(anchor, carPlanning && !panel)
        bindTotal(anchor.rootView, anchor, info?.takeIf { carPlanning && !panel })
        bindSmart(anchor)
        if (carPlanning) VoltTripQuestions.onTrip(anchor, info)
        if (panel) {
            anchor.isVisible = false
            row.isVisible = false
            return
        }
        val arrival = info?.takeIf { controller.isVehicleRouterType && !controller.isFollowingTrack }
            ?.let { VoltNavBattery.arrivalLine(ctx, it) }
        bindBattery(row, anchor, info, arrival, carPlanning)
    }

    /** Last: it takes the place of what the rest says of the routes and of the price. */
    private fun bindSmart(anchor: View) {
        val panel = generateSequence(anchor) { it.parent as? View }.firstOrNull { it.id == R.id.altitude_chart_panel }
        val compact = anchor.rootView.findViewById<View>(R.id.volt_trip_compact)
            ?: anchor.context.hostActivity()?.findViewById(R.id.volt_trip_compact)
        if (panel != null && compact != null) VoltSmartPanel.bind(compact, panel)
    }

    /** The time of a car without the trip sheet, in the headline: the line under the costs would repeat it. */
    internal fun bindTotal(root: View, line: View, info: RoutingInfo?) {
        val total = root.findViewById<TextView>(R.id.volt_plan_total) ?: return
        val km = info?.let(VoltNavBattery::remainingKm)
        total.isVisible = km != null
        if (info == null || km == null) return
        val ctx = root.context
        val seconds = info.totalTimeInSeconds.toLong() + VoltMealStay.seconds()
        val arrival = VoltTripSheetView.clock(ctx, VoltDeparture.atMs() + seconds * MS_PER_S)
        total.text = VoltTripSheetView.total(ctx, seconds, km, arrival)
        line.isVisible = false
    }

    /** A car without the trip sheet, which has its own. */
    private fun bindDepartureTime(anchor: View, shown: Boolean) {
        val chip = anchor.rootView.findViewById<TextView>(R.id.volt_departure_plain) ?: return
        chip.isVisible = shown
        if (shown) VoltDepartureSheet.bindChip(chip, VoltDeparture.plannedMs)
    }

    /** The meal of a car without the trip sheet, which has its own line. */
    private fun bindMeal(anchor: View, shown: Boolean) {
        val chip = anchor.rootView.findViewById<TextView>(R.id.volt_meal_plain) ?: return
        val line = if (shown) VoltMealText.line(chip.context) else null
        chip.isVisible = line != null
        chip.text = line
        chip.setOnClickListener { VoltMealText.edit(it.context) }
    }

    /** The arrival line of a trip without the trip sheet, or what is missing to have it. */
    private fun bindBattery(
        row: View,
        anchor: View,
        info: RoutingInfo?,
        arrival: VoltNavBattery.Line?,
        carPlanning: Boolean,
    ) {
        val ctx = anchor.context
        val noVehicle = if (arrival != null && carPlanning) vehiclePrompt(ctx) else null
        val line = noVehicle ?: arrival ?: departure(ctx, carPlanning)
        row.isVisible = line != null
        if (line == null) return
        row.setOnClickListener {
            if (noVehicle != null) ctx.startActivity(VoltGarageActivity.intent(ctx)) else askLevel(anchor, info)
        }
        bindDeparture(row, arrival != null && noVehicle == null)
        draw(row, line)
    }

    /**
     * A level but an empty garage: no charging stop is ever planned then ([fr.hexoria.volt.app.VoltTripPrep.applies]),
     * so « a charge is needed », worked out for a car of no make, would lead nowhere. The vehicle is asked for instead.
     */
    internal fun vehiclePrompt(ctx: Context): VoltNavBattery.Line? {
        if (VoltGarage.selected(ctx) != null) return null
        return VoltNavBattery.Line(ctx.getString(R.string.volt_route_no_vehicle), VoltNavBattery.Level.WARNING)
    }

    private fun scheduleRefresh(row: View, anchor: View, info: RoutingInfo?) {
        if (info == null || !RoutingController.get().isPlanning) return
        val refresh = Runnable { if (RoutingController.get().isPlanning) bind(anchor, info) }
        row.setTag(R.id.volt_route_ev, refresh)
        row.postDelayed(refresh, REFRESH_MS)
    }

    private fun askLevel(anchor: View, info: RoutingInfo?) {
        if (!RoutingController.get().isPlanning) return
        VoltBatteryPicker.show(anchor.context) {
            // The level is an input of the trip: a change plans the charging stops again.
            fr.hexoria.volt.app.VoltTripPrep.onInputsChanged()
            // Turned meanwhile: the new screen draws its own line.
            if (anchor.isAttachedToWindow) bind(anchor, info)
        }
    }

    /**
     * A vehicle with a battery to plug in and no arrival line: its level is asked for when it is missing. The known
     * level of a plug-in hybrid, counted in the cost row, is said with where it comes from: a tap corrects it.
     */
    internal fun departure(ctx: Context, carPlanning: Boolean): VoltNavBattery.Line? {
        val profile = VoltGarage.selected(ctx)?.batteryProfile()
        if (!carPlanning || profile == null) return null
        if (VoltVehicle.freshBattery() == null) {
            val asked = ctx.getString(R.string.volt_route_departure_missing)
            return VoltNavBattery.Line(asked, VoltNavBattery.Level.WARNING)
        }
        val known = VoltBatteryUi.provenanceLines(ctx).firstOrNull()?.takeIf { profile.plugInHybrid } ?: return null
        return VoltNavBattery.Line(ctx.getString(R.string.volt_route_departure, known), VoltNavBattery.Level.NORMAL)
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
