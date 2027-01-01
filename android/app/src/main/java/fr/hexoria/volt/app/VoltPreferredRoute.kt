package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.app.smart.VoltSmartTrip
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptions

/**
 * Which route of [VoltTripPrep] is shown by itself: the router's default is its fastest drive; once charging is counted
 * another route may clearly beat it ([TripOptions.preferred], Amiens 30 %). Shown instead, once per trip and level,
 * never over the driver's choice. That choice rests on the other route's estimate: when the route really built does
 * not keep it (Amiens 30 %, candidate 2: estimate 1 h 02 without charge, built 1 h 06 with one), the route whose
 * figures are checked and better is shown again, once.
 */
internal object VoltPreferredRoute {
    private const val TAG = "VoltTrip"

    /** Trip and level the automatic choice was made for, and taken back for. */
    private var autoFor: String? = null
    private var revertedFor: String? = null

    /** Destination, car and roads the driver chose a route for: a stop, a level or the way driven changes none. */
    private var driverFor: String? = null

    /** The routes last offered with the one shown, and the one VoltNav itself showed: another is the driver's tap. */
    private var seen: List<RouteVariant> = emptyList()
    private var seenActive = -1
    private var autoShown: Int? = null

    fun keyOf(k: TripKey?): String? = k?.run {
        listOf(start, finish, userStops, vehicleId, socPercent, routing, prefs.choice).toString()
    }

    /** The driver's choice: no automatic one any more for this destination, until the planning is closed. */
    fun driverChose(finish: String? = VoltTripPrep.finishKey()) {
        driverFor = destination(finish)
    }

    /** VoltNav is about to show this route by itself. */
    fun showing(variant: Int) {
        autoShown = variant
    }

    /** The route on screen is the driver's, picked in a list or on the map: asked at each route built. */
    fun isDrivers(): Boolean {
        val offered = VoltRouteAlternatives.offered()
        val active = offered.indexOfFirst { it.active }
        val routes = offered.map { it.copy(active = false) }
        if (routes != seen) {
            autoShown = null
        } else if (routes.size > 1 && active != seenActive && active != autoShown) {
            driverChose()
        }
        seen = routes
        seenActive = active
        return driverFor != null && driverFor == destination(VoltTripPrep.finishKey())
    }

    private fun destination(finish: String?): String? = finish?.let {
        listOf(it, VoltTripPrep.appContext?.let(VoltGarage::selected)?.id, VoltRouteAvoids.routingKey()).toString()
    }

    /** The planning was closed: the same trip asked again later starts afresh. */
    fun forget() {
        VoltSmartTrip.forget()
        autoFor = null
        revertedFor = null
        driverFor = null
        seen = emptyList()
        autoShown = null
    }

    /** The route on screen changed by itself: said, with where the other one is. */
    fun tell(context: Context) = Toast.makeText(context, R.string.volt_route_switched, Toast.LENGTH_LONG).show()

    /** The route to show instead of the active one, or null. */
    fun toShow(tripKey: TripKey?, options: TripOptions): TripOption? {
        val key = keyOf(tripKey) ?: return null
        if (key == revertedFor || isDrivers()) return null
        val smart = VoltTripPrep.appContext?.takeIf(VoltSmart::isOn)
        val better = if (smart != null) {
            VoltSmartTrip.better(smart, options.all)
        } else {
            VoltEconomyRoute.better(options, key == autoFor)
        } ?: return null
        if (key == autoFor) {
            if (!better.checked) return null
            revertedFor = key
            Log.i(TAG, "Route ${better.variant} kept its checked figures, the automatic choice did not: back to it")
        } else {
            autoFor = key
            Log.i(TAG, "Route ${better.variant} beats the shown one with charging counted: showing it")
        }
        return better
    }
}
