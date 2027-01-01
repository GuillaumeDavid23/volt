package fr.hexoria.volt.app.smart

import android.content.Context
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltDriveRoutes
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltNavRoutes
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.app.VoltRouteAlternatives
import fr.hexoria.volt.app.VoltRouteSearch
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.VoltTripVariants
import fr.hexoria.volt.app.ui.VoltDepartureSheet
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.smart.ChargeOption
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.trip.TripOption

/** Puts the smart planner in the planning sheet, for an electric trip and for any other car. */
object VoltSmartPanel {
    /** What the sheet of the 6.2 says of the routes and of the price, said here instead. */
    private val REPLACED = listOf(
        R.id.volt_trip_alternatives_title,
        R.id.volt_trip_alternatives,
        R.id.volt_trip_alone,
        R.id.volt_trip_energy,
        R.id.volt_trip_compare,
        R.id.volt_drive_routes,
        R.id.volt_route_cost_compare,
        R.id.volt_departure_plain,
    )

    /** The car of the trip burns fuel, or none is chosen: the folded sheet is the smart planner's too. */
    fun hasDriveSheet(context: Context): Boolean = VoltSmart.isOn(context) && VoltDriveRoutes.applies(context)

    /** After the usual figures of [compact] and [panel]. */
    fun bind(compact: View, panel: View) {
        val ctx = panel.context
        val on = VoltSmart.isOn(ctx) && compact.isVisible
        val advice = if (on) VoltSmartTrip.advice(ctx) else null
        advice?.let(VoltLiveRoutes::remember)
        val searching = VoltRouteSearch.isSearching()
        val pricing = VoltTolls.isWorking()
        // Through a stop of the driver there is one route to speak of: nothing to compare it with.
        val told = advice?.takeIf { it.cards.size > 1 || VoltAutoStops.userStops().isEmpty() }
        val active = if (VoltTripPrep.applies()) VoltRouteAlternatives.activeVariant() else shownDrive(ctx)?.variant
        val route = advice?.run { cards + others }?.firstOrNull { it.route.option.active }?.route
        val details = route?.let { input(ctx, advice, it, pricing) }
        show(compact, panel, VoltSmartStrip.Input(told, active, searching, pricing), details, Actions(ctx))
        if (!on) return
        if (route != null && !searching && !VoltTripPrep.isWorking()) VoltArriveBy.onTrip(route.totalS)
        replace(compact, panel)
        VoltTolls.whenReady(this) { VoltTripPrep.notifyChanged() }
    }

    internal fun show(
        compact: View,
        panel: View,
        strip: VoltSmartStrip.Input,
        details: VoltSmartDetails.Input?,
        actions: VoltSmartDetails.Actions,
    ) {
        VoltSmartStrip.bind(compact.findViewById(R.id.volt_smart_strip), strip, actions::choose)
        VoltSmartDetails.bind(panel.findViewById(R.id.volt_smart_details), details, actions)
        // The routes to choose from come first and the map keeps its room; the line of the trip shows the charges.
        if ((strip.advice?.cards?.size ?: 0) > 1) compact.findViewById<View>(R.id.volt_prep_first).isVisible = false
    }

    internal fun replace(compact: View, panel: View) = REPLACED.forEach { id ->
        (panel.findViewById(id) ?: compact.findViewById<View>(id))?.isVisible = false
    }

    private fun input(ctx: Context, advice: TripAdvice, route: RouteFigures, pricing: Boolean): VoltSmartDetails.Input {
        val electric = VoltTripPrep.applies()
        val found = if (electric) VoltSmartStudies.electric(ctx) else VoltSmartStudies.fuel(ctx, route.option)
        return VoltSmartDetails.Input(advice, route, VoltSmartText.name(VoltSmart.style(ctx)), found, pricing)
    }

    private fun shownDrive(ctx: Context): TripOption? = VoltDriveRoutes.current(ctx).firstOrNull { it.active }

    /** The headline of a car without any charge to plan: where to, how long, when, and what it burns. */
    fun bindDrive(compact: View, info: RoutingInfo?) {
        val ctx = compact.context
        compact.isVisible = RoutingController.get().endPoint != null
        if (!compact.isVisible) return
        compact.findViewById<TextView>(R.id.volt_trip_destination).apply {
            val name = VoltNavTrip.destinationName()
            isVisible = name != null
            text = name?.let { ctx.getString(VoltNavRoutes.destinationText(), it) }
        }
        VoltDepartureSheet.bindChip(compact.findViewById(R.id.volt_departure), VoltDeparture.plannedMs)
        ELECTRIC.forEach { compact.findViewById<View>(it).isVisible = false }
        val shown = shownDrive(ctx).takeIf { info != null }
        compact.findViewById<TextView>(R.id.volt_trip_total).text = when {
            info == null -> "…"

            else -> {
                val seconds = shown?.totalS ?: info.totalTimeInSeconds.toDouble()
                val arrival = VoltTripSheetView.clock(ctx, VoltDeparture.atMs() + (seconds * MS).toLong())
                val km = VoltNavBattery.remainingKm(info) ?: shown?.distanceKm ?: 0.0
                VoltTripSheetView.total(ctx, seconds.toLong(), km, arrival)
            }
        }
        val cost = shown?.totalCost as? fr.hexoria.volt.ev.cost.Money.Known
        compact.findViewById<TextView>(R.id.volt_trip_arrival).apply {
            isVisible = cost != null
            text = cost?.let { VoltSmartText.price(ctx, it, false) }
            TextViewCompat.setCompoundDrawablesRelativeWithIntrinsicBounds(this, R.drawable.ic_volt_cost, 0, 0, 0)
        }
    }

    private val ELECTRIC = listOf(
        R.id.volt_prep_strip_block,
        R.id.volt_prep_first,
        R.id.volt_trip_topup,
        R.id.volt_trip_slower,
        R.id.volt_trip_status,
        R.id.volt_trip_first_charger,
        R.id.volt_trip_ask,
    )

    private class Actions(private val ctx: Context) : VoltSmartDetails.Actions {
        override fun choose(option: TripOption) = VoltSmartTrip.choose(option)

        override fun charge(option: ChargeOption) {
            if (VoltTripPrep.usePlan(option.studied.plan)) {
                Toast.makeText(ctx, R.string.volt_smart_charge_applied, Toast.LENGTH_SHORT).show()
            }
        }

        override fun leave(departMs: Long) = VoltDeparture.set(departMs)

        override fun prices() = VoltRouteCost.editPrices(ctx) { VoltTripPrep.onPricesChanged() }

        override fun preferences() {
            VoltSmartPrefsSheet.show(ctx) { onPreferences(ctx) }
        }
    }

    /**
     * The driver changed what matters to them: the route is chosen again, their earlier pick included. Plugs, kinds of
     * charge and brands change the stops themselves: the charges are planned again, unless their inputs are the same.
     */
    internal fun onPreferences(context: Context) {
        VoltTripVariants.preferencesChanged()
        if (!VoltTripPrep.applies()) VoltDriveRoutes.preferencesChanged(context)
        VoltTripPrep.onPricesChanged()
    }

    private const val MS = 1000
}
