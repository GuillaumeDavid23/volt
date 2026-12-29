package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Location
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.trip.LevelWatch
import fr.hexoria.volt.ev.trip.PlanCheck

/**
 * Offers the charging screen when the car reaches a charging stop that Volt added to the route (A3-4). The offer is
 * a line of the navigation panel, never a screen that opens by itself while driving.
 */
object VoltChargeOffer {
    private data class Planned(val stationKw: Double, val departureSoc: Double, val energy: ChargeStopEnergy)

    private val planned = mutableMapOf<String, Planned>()

    /**
     * Called by the charge planner for each stop it adds, so the screen opens with the station power and target and
     * the trip cost counts the stop's energy.
     */
    fun remember(title: String, stationKw: Double, departureSoc: Double, energy: ChargeStopEnergy) {
        planned[title] = Planned(stationKw, departureSoc, energy)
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

    /** `Framework.nativeVoltPassStop`, replaced by JVM tests. */
    internal var passStop: () -> Boolean = { Framework.nativeVoltPassStop() }

    /** The charging stop the car has reached and not left yet, null on the road and when it drives past. */
    internal fun reachedStop(context: Context): RouteMarkData? {
        val here = MwmApplication.from(context).locationHelper.savedLocation ?: return null
        val points = VoltTripResume.routePoints()
        val passed = passedStop(points, here)?.takeIf { here.speed < DRIVING_ON_MPS }
        return passed ?: nextStop(points, here, PARKED_M)?.takeIf { here.speed < STANDING_MPS }
    }

    private fun passedStop(points: Array<RouteMarkData>, here: Location) = points.lastOrNull {
        it.mIsPassed && VoltAutoStops.isChargingStop(it) && metersTo(it, here) <= AT_CHARGER_M
    }

    /** The next point of the route when it is a charging stop within [meters]. */
    private fun nextStop(points: Array<RouteMarkData>, here: Location, meters: Int) = points
        .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
        .minByOrNull { it.mIntermediateIndex }
        ?.takeIf { VoltAutoStops.isChargingStop(it) && metersTo(it, here) <= meters }

    private fun metersTo(p: RouteMarkData, here: Location): Float {
        val meters = FloatArray(1)
        Location.distanceBetween(here.latitude, here.longitude, p.mLat, p.mLon, meters)
        return meters[0]
    }

    /**
     * The router counts a stop as done within 10 m of its point only, while a car often charges across the car park:
     * the guidance would then lead back to the charger. The stop is done once a charge is followed there
     * ([charging]), or when the car stood at it for [standingMs], long enough for one.
     */
    internal fun passStopWhereParked(here: Location, charging: Boolean, standingMs: Long) {
        if (!charging && standingMs < LevelWatch.SHORTEST_CHARGE_MS) return
        val points = VoltTripResume.routePoints()
        if (passedStop(points, here) != null) return
        if (nextStop(points, here, if (charging) AT_CHARGER_M else PARKED_M) != null) passStop()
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
        // Counted again after the last charge, unless the driver keeps a stop the trip can do without.
        val after = entry?.takeIf { it.afterCharge }?.stop
            ?.takeIf { it.departureSocPercent - it.arrivalSocPercent >= PlanCheck.MIN_USEFUL_POINTS }
        val charge = leg?.stop ?: entry?.stop
        val kept = stop?.let { planned[it.mTitle] }
        return VoltChargeActivity.intent(
            context,
            charge?.stationOnRoute?.station?.maxPowerKw ?: kept?.stationKw,
            after?.departureSocPercent ?: leg?.chargeTo ?: charge?.departureSocPercent ?: kept?.departureSoc,
        )
    }

    private const val AT_CHARGER_M = 300

    /** A stop not passed yet: near enough that the car is in its car park, not on the road before it. */
    private const val PARKED_M = 100
    private const val STANDING_MPS = 2f

    /** Nobody stops at a charger at 30 km/h: the car drives past it, or leaves it. */
    private const val DRIVING_ON_MPS = 8.4f

    /** A charge at the stop where the car stands was recorded: nothing more to offer there. */
    private var recorded = false

    internal fun onChargeRecorded() {
        recorded = true
    }

    /** Navigation panel hook: called on each routing update. */
    @JvmStatic
    fun onRouteProgress(activity: Activity, panel: View) = bind(panel, reachedStop(activity))

    /** The offer stays in the panel as long as the car is at [stop]; during a charge it leads back to its screen. */
    internal fun bind(panel: View, stop: RouteMarkData?) {
        if (stop == null) recorded = false
        val row = panel.findViewById<View>(R.id.volt_nav_charge_prompt)
        val context = panel.context
        val charging = VoltChargeStore.active(context) != null
        row.isVisible = stop != null && (charging || !recorded)
        if (stop == null) return
        val name = stop.mTitle.orEmpty().removePrefix(ChargingStopMarks.TITLE_PREFIX)
        val text = if (charging) {
            context.getString(R.string.volt_prep_charging)
        } else {
            context.getString(R.string.volt_charge_offer, name)
        }
        // Set only on change: a screen reader says each new text.
        val view = panel.findViewById<TextView>(R.id.volt_nav_charge_text)
        if (view.text.toString() != text) view.text = text
        // The whole card opens it: the panel changes height with the levels, and the button moves under the finger.
        val open = View.OnClickListener { context.startActivity(screen(context, stop)) }
        row.setOnClickListener(open)
        panel.findViewById<View>(R.id.volt_nav_charge_follow).setOnClickListener(open)
    }
}
