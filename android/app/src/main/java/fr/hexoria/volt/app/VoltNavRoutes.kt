package fr.hexoria.volt.app

import app.organicmaps.sdk.routing.RoutingController

/**
 * « Itinéraires » during guidance (Alpha 4.5): back to the route preparation from where the car is, the route kept
 * (stops, VoltNav's charging stops and the trip kept by [VoltTripResume], as « stop and keep the route » of
 * [VoltNavBack]). The route is built again from the current position, so a trip without charging stops gets the
 * router's alternatives from here, each with its charging plan; « Démarrer » starts the guidance again.
 *
 * Limit: the router offers no alternatives on a route through stops. The alternatives kept for a trip through
 * VoltNav's charging stops were read at the departure: they are forgotten here rather than shown with stale figures.
 */
object VoltNavRoutes {
    @JvmStatic
    fun reopen() {
        val routing = RoutingController.get()
        if (!routing.isNavigating) return
        if (VoltAutoStops.ahead().isNotEmpty()) VoltRouteAlternatives.forget()
        VoltTripResume.onKeepRoute()
        routing.resetToPlanningStateIfNavigating()
    }
}
