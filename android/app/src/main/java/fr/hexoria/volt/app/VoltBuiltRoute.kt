package fr.hexoria.volt.app

import android.util.Log
import app.organicmaps.sdk.routing.RouteMarkData
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.BuiltRouteCheck

/**
 * The battery on a route whose stops changed in guidance ([BuiltRouteCheck]): looked at from the first figures on it
 * until it holds or the driver answered. Main thread.
 */
internal object VoltBuiltRoute {
    private const val TAG = "VoltReplan"
    private var toCheck = false
    private var building = false
    private var told = false

    /** @param building the new route is not followed yet: looked at again once it is. */
    fun changed(building: Boolean) {
        toCheck = true
        told = false
        this.building = building
    }

    fun onRouteBuilt() {
        if (building) changed(building = false)
    }

    /** The driver answered, or the trip is over. */
    fun forget() {
        toCheck = false
        told = false
        building = false
    }

    /** What the battery does not cover on [trip], null when all is well or nothing is to be checked. */
    fun gap(trip: VoltSpareCharge.Trip, prefs: PlannerPreferences): BuiltRouteCheck.Gap? {
        if (!toCheck) return null
        val now = System.currentTimeMillis()
        val level = VoltVehicle.freshBattery(now)?.socPercent ?: return null
        val ahead = VoltSpareCharge.pointsAhead()
        val planned = VoltSpareCharge.planned(ahead, trip) ?: return null
        // The weather of the hours to come, not of the start of the guidance.
        val estimator = VoltVehicle.planningEstimator(now).goingOnAt(now)
        val result = BuiltRouteCheck(
            VoltVehicle.planningProfile(now),
            estimator,
            prefs,
        ).run(trip.rest, planned, level, told)
        val gap = result.gap
        if (gap != null != told) Log.i(TAG, "New route from $level %: ${gap ?: "covered"}")
        told = gap != null
        toCheck = told
        if (gap == null) chargeMore(ahead, planned, result.charges)
        return gap
    }

    /** Where this road needs a few points more than the estimated one, the charge planned there says so. */
    private fun chargeMore(ahead: List<RouteMarkData>, planned: List<ChargeStop>, needed: List<ChargeStop>) {
        ahead.filter { VoltAutoStops.isChargingStop(it) }.forEachIndexed { i, point ->
            if (needed[i].departureSocPercent <= planned[i].departureSocPercent) return@forEachIndexed
            // Its place counts from the start of the route there, from the car here.
            val place = VoltNavTrip.plannedCharge(point)?.stationOnRoute ?: return@forEachIndexed
            VoltAutoStops.afterCharge(point, needed[i].copy(stationOnRoute = place))
        }
    }
}
