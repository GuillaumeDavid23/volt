package fr.hexoria.volt.app

import android.content.Context
import android.os.Looper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.RestOfTrip
import fr.hexoria.volt.ev.charge.RoadAhead

/** The road left on the route in progress, for the charging screen. Main thread. */
object VoltRoadAhead {
    /** [trip] is null when a charge planned ahead is not one VoltNav chose: its power is not known. */
    class Seen(val road: RoadAhead, val trip: RestOfTrip?)

    /** Null without a car route or an electric vehicle: nothing is then said of an arrival. */
    internal var now: (Context) -> Seen? = ::onRoute

    private fun onRoute(context: Context): Seen? {
        val controller = RoutingController.get()
        val onRoute = (controller.isNavigating || controller.isPlanning) && controller.isVehicleRouterType
        if (!onRoute || VoltGarage.selected(context)?.toEnergyProfile() == null) return null
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return null
        val travelledKm = (Framework.nativeGetRouteDistanceFromBeginM() / M_PER_KM).coerceAtLeast(0.0)
        val remainingKm = corridor.lengthKm - travelledKm
        val ahead = Framework.nativeGetRoutePoints().filter { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
        val marks = ahead.map { corridor.kmAhead(it.mLat, it.mLon, remainingKm) }
        // A charge whose place on the road is not clear: the level it needs would be a guess.
        if (marks.any { it == null }) return null
        val rest = corridor.segmentsAhead(remainingKm)
        val profile = VoltVehicle.planningProfile()
        val estimator = VoltVehicle.planningEstimator()
        val next = ahead.zip(marks.filterNotNull()).filter { (_, km) -> km > ChargeReplanner.LEAVING_KM }
        val road = RoadAhead.of(rest, next.minOfOrNull { (_, km) -> km }, profile, estimator) ?: return null
        val planned = next.map { (point, km) ->
            VoltAutoStops.chargeEntry(point)?.stop?.stationOnRoute?.copy(routeKm = km)
        }
        val prefs = VoltDestinationCharge.onRoute(VoltChargeTariffs.plannerPrefs(context))
        val trip = planned.filterNotNull().takeIf { it.size == planned.size }
            ?.let { RestOfTrip(rest, it, profile, estimator, prefs, VoltDestinationCharge.chargesThere()) }
        return Seen(road, trip)
    }

    /** What is driven of the route in progress; null without one, or off the main thread, which the engine is on. */
    internal fun drivenKm(): Double? {
        if (Looper.myLooper() != Looper.getMainLooper()) return null
        return (Framework.nativeGetRouteDistanceFromBeginM() / M_PER_KM).takeIf { it >= 0 }
    }

    private const val M_PER_KM = 1000.0
}
