package fr.hexoria.volt.app

import android.app.Activity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.ev.ChargingStopMarks

/**
 * Offers the charging screen when the car reaches a charging stop that Volt added to the route (A3-4). The offer is
 * a dismissable bar, never a screen that opens by itself while driving, and it is made once per stop.
 */
object VoltChargeOffer {
    private data class Planned(val stationKw: Double, val departureSoc: Double)

    private val planned = mutableMapOf<String, Planned>()
    private val offered = mutableSetOf<String>()

    /** Called by the charge planner for each stop it adds, so the screen opens with the station power and target. */
    fun remember(title: String, stationKw: Double, departureSoc: Double) {
        planned[title] = Planned(stationKw, departureSoc)
        offered.remove(title)
    }

    /** Navigation panel hook: called on each routing update. */
    @JvmStatic
    fun onRouteProgress(activity: Activity) {
        val stops = Framework.nativeGetRoutePoints().filter {
            it.mPointType == RouteMarkType.Intermediate && ChargingStopMarks.isChargingStop(it.mTitle)
        }
        if (stops.isEmpty()) return
        val reached = stops.firstOrNull { it.mIsPassed && it.mTitle !in offered } ?: return
        val title = reached.mTitle ?: return
        offered += title
        if (VoltChargeStore.active(activity) != null) return
        val plan = planned[title]
        val root = activity.findViewById<android.view.View>(android.R.id.content) ?: return
        Snackbar.make(
            root,
            activity.getString(R.string.volt_charge_offer, title.removePrefix(ChargingStopMarks.TITLE_PREFIX)),
            OFFER_MS,
        ).setAction(R.string.volt_charge_offer_action) {
            activity.startActivity(VoltChargeActivity.intent(activity, plan?.stationKw, plan?.departureSoc))
        }.show()
    }

    private const val OFFER_MS = 20_000
}
