package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController

/**
 * A stop the driver adds from the search or a place page, or takes off, while guided. The core goes back to the
 * preparation for it, without directions, and VoltNav then asked when they leave. Here the present route goes on until
 * the new one is ready, and stays when there is none ([VoltStopAdder], [VoltGuidedStops]). Main thread.
 */
object VoltDriverStops {
    /** @return false when it is not for the guidance: the usual way applies. */
    @JvmStatic
    fun add(context: Context, stop: MapObject): Boolean {
        val routing = RoutingController.get()
        // Too many stops: refused by the usual way, which says so and leaves the guidance alone.
        if (!applies(routing) || !routing.isStopPointAllowed) return false
        val app = context.applicationContext
        if (VoltStopAdder.busy) {
            VoltStopAdder.tellBusy(app)
            return true
        }
        val added = VoltStopAdder.Stop("driver:${stop.lat},${stop.lon}", stop.lat, stop.lon) { stop }
        VoltStopAdder.add(app, listOf(added)) { failedId, _ -> if (failedId == null) changed() }
        return true
    }

    /** @return false when [stop] is not a stop ahead of the guidance: the usual way applies. */
    @JvmStatic
    fun remove(context: Context, stop: MapObject): Boolean {
        val info = stop.routePointInfo ?: return false
        if (!applies(RoutingController.get()) || info.mMarkType != RouteMarkType.Intermediate) return false
        val point = VoltSpareCharge.pointsAhead().firstOrNull { it.mIntermediateIndex == info.mIntermediateIndex }
            ?: return false
        if (VoltStopAdder.busy) {
            VoltStopAdder.tellBusy(context.applicationContext)
        } else {
            VoltGuidedStops.remove(context, listOf(point)) { changed() }
        }
        return true
    }

    private fun applies(routing: RoutingController) = routing.isNavigating && routing.isVehicleRouterType &&
        !routing.isFollowingTrack && !routing.isWaitingPoiPick

    /** The arrival planned was that of the other stops: the battery is judged again on the new route. */
    private fun changed() {
        VoltEnRouteCharge.onStopsChanged(null)
        VoltTripResume.onTripChanged()
    }
}
