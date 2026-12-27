package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.RoadAhead

/** The road left on the route in progress, for the charging screen. Main thread. */
object VoltRoadAhead {
    /** Null without a car route or an electric vehicle: nothing is then said of an arrival. */
    internal var now: (Context) -> RoadAhead? = ::onRoute

    private fun onRoute(context: Context): RoadAhead? {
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
        return RoadAhead.of(
            corridor.segmentsAhead(remainingKm),
            marks.filterNotNull().filter { it > ChargeReplanner.LEAVING_KM }.minOrNull(),
            VoltVehicle.planningProfile(),
            VoltVehicle.planningEstimator(),
        )
    }

    private const val M_PER_KM = 1000.0
}
