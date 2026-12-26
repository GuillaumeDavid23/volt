package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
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

    /** Trip and level the automatic choice was made for, taken back for, and those the driver chose a route for. */
    private var autoFor: String? = null
    private var revertedFor: String? = null
    private var driverFor: String? = null

    fun keyOf(k: TripKey?): String? = k?.run {
        listOf(start, finish, userStops, vehicleId, socPercent, routing, prefs.choice).toString()
    }

    /** The driver's choice: no automatic one any more for this trip and level. */
    fun driverChose(key: TripKey?) {
        keyOf(key)?.let { driverFor = it }
    }

    /** The planning was closed: the same trip asked again later starts afresh. */
    fun forget() {
        autoFor = null
        revertedFor = null
        driverFor = null
    }

    /** The route on screen changed by itself: said, with where the other one is. */
    fun tell(context: Context) = Toast.makeText(context, R.string.volt_route_switched, Toast.LENGTH_LONG).show()

    /** The route to show instead of the active one, or null. */
    fun toShow(tripKey: TripKey?, options: TripOptions): TripOption? {
        val key = keyOf(tripKey) ?: return null
        if (key == driverFor || key == revertedFor) return null
        val better = VoltEconomyRoute.better(options, key == autoFor) ?: return null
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
