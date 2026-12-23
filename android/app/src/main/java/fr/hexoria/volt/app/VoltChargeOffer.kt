package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Location
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.cost.ChargeStopEnergy

/**
 * Offers the charging screen when the car reaches a charging stop that Volt added to the route (A3-4). The offer is
 * a dismissable bar, never a screen that opens by itself while driving, and it is made once per stop.
 */
object VoltChargeOffer {
    private data class Planned(val stationKw: Double, val departureSoc: Double, val energy: ChargeStopEnergy)

    private val planned = mutableMapOf<String, Planned>()
    private val offered = mutableSetOf<String>()

    /**
     * Called by the charge planner for each stop it adds, so the screen opens with the station power and target and
     * the trip cost counts the stop's energy.
     */
    fun remember(title: String, stationKw: Double, departureSoc: Double, energy: ChargeStopEnergy) {
        planned[title] = Planned(stationKw, departureSoc, energy)
        offered.remove(title)
    }

    /** Energy of the planned charging stops still on the current route, in route order. */
    @JvmStatic
    fun plannedStops(): List<ChargeStopEnergy> {
        // The route check recomputes each charge on the real route: prefer its figures to the planner's.
        val checked = VoltTripPrep.lastCheck?.legs.orEmpty().mapNotNull { leg ->
            val stop = leg.stop ?: return@mapNotNull null
            val to = leg.chargeTo ?: return@mapNotNull null
            val kwh = (to - leg.socArrival).coerceAtLeast(0.0) / 100 * VoltTripPrep.profileOfPlan().usableCapacityKwh
            stop.stationOnRoute.station.id to ChargeStopEnergy(kwh, leg.chargeTimeS / 60, kind(stop))
        }.toMap()
        return Framework.nativeGetRoutePoints()
            .filter { VoltAutoStops.isChargingStop(it) }
            .mapNotNull { p ->
                val entry = VoltAutoStops.chargeEntry(p)
                entry?.let { checked[it.stationId] } ?: entry?.stop?.let { energyOf(it) } ?: planned[p.mTitle]?.energy
            }
    }

    private fun kind(stop: fr.hexoria.volt.ev.ChargeStop) = if (stop.stationOnRoute.station.maxPowerKw > AC_MAX_KW) {
        fr.hexoria.volt.ev.cost.ChargerKind.DC
    } else {
        fr.hexoria.volt.ev.cost.ChargerKind.AC
    }

    private fun energyOf(stop: fr.hexoria.volt.ev.ChargeStop): ChargeStopEnergy {
        val kwh = (stop.departureSocPercent - stop.arrivalSocPercent).coerceAtLeast(0.0) / 100 *
            VoltTripPrep.profileOfPlan().usableCapacityKwh
        return ChargeStopEnergy(kwh, stop.chargeTimeS / 60, kind(stop))
    }

    private const val AC_MAX_KW = 22.0

    /** The charging stop the car has reached and not left yet, null on the road. */
    internal fun reachedStop(context: Context): RouteMarkData? {
        val here = MwmApplication.from(context).locationHelper.savedLocation ?: return null
        val meters = FloatArray(1)
        return Framework.nativeGetRoutePoints().lastOrNull {
            if (!it.mIsPassed || !VoltAutoStops.isChargingStop(it)) return@lastOrNull false
            Location.distanceBetween(here.latitude, here.longitude, it.mLat, it.mLon, meters)
            meters[0] <= AT_CHARGER_M
        }
    }

    /** The charging screen, with the plan's station power and target when the car is at a planned stop. */
    fun screen(context: Context): Intent = screen(context, reachedStop(context))

    /**
     * Same order as [plannedStops]: the route check, the planner's stop, then what [remember] kept by title, which
     * alone was lost with the process.
     */
    internal fun screen(context: Context, stop: RouteMarkData?): Intent {
        val entry = stop?.let { VoltAutoStops.chargeEntry(it) }
        val leg = entry?.let { e ->
            VoltTripPrep.lastCheck?.legs?.firstOrNull { it.stop?.stationOnRoute?.station?.id == e.stationId }
        }
        val charge = leg?.stop ?: entry?.stop
        val kept = stop?.let { planned[it.mTitle] }
        return VoltChargeActivity.intent(
            context,
            charge?.stationOnRoute?.station?.maxPowerKw ?: kept?.stationKw,
            leg?.chargeTo ?: charge?.departureSocPercent ?: kept?.departureSoc,
        )
    }

    private const val AT_CHARGER_M = 300

    /** Navigation panel hook: called on each routing update. */
    @JvmStatic
    fun onRouteProgress(activity: Activity) {
        val stops = Framework.nativeGetRoutePoints().filter {
            VoltAutoStops.isChargingStop(it)
        }
        if (stops.isEmpty()) return
        val reached = stops.firstOrNull { it.mIsPassed && it.mTitle !in offered } ?: return
        val title = reached.mTitle ?: return
        offered += title
        if (VoltChargeStore.active(activity) != null) return
        val root = activity.findViewById<android.view.View>(android.R.id.content) ?: return
        Snackbar.make(
            root,
            activity.getString(R.string.volt_charge_offer, title.removePrefix(ChargingStopMarks.TITLE_PREFIX)),
            OFFER_MS,
        ).setAction(R.string.volt_charge_offer_action) {
            activity.startActivity(screen(activity, reached))
        }.show()
    }

    private const val OFFER_MS = 20_000
}
