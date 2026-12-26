package fr.hexoria.volt.app

import androidx.annotation.StringRes
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController

/**
 * « Itinéraires » during guidance (Alpha 4.5): back to the route preparation from where the car is, the route kept
 * (stops, VoltNav's charging stops and the trip kept by [VoltTripResume], as « stop and keep the route » of
 * [VoltNavBack]). The route is built again from the current position, so a trip without charging stops gets the
 * router's alternatives from here, each with its charging plan; « Reprendre » starts the guidance again;
 * until then the panel says that it is paused.
 *
 * Limit: the router offers no alternatives on a route through stops. The alternatives kept for a trip through
 * VoltNav's charging stops were read at the departure: they are forgotten here rather than shown with stale figures.
 */
object VoltNavRoutes {
    /** The destination whose guidance waits behind the preparation; the driver did not ask to stop it. */
    private var pausedFor: String? = null

    @JvmStatic
    fun isPaused(): Boolean =
        pausedFor != null && RoutingController.get().isPlanning && pausedFor == VoltTripPrep.finishKey()

    /** « Vers … », or « Guidage en pause · vers … ». */
    @StringRes
    fun destinationText(): Int =
        if (isPaused()) R.string.volt_trip_destination_paused else R.string.volt_trip_destination

    /** The start button's: « Démarrer », or « Reprendre » for a paused guidance. */
    @JvmStatic
    @StringRes
    fun startText(): Int = if (isPaused()) R.string.volt_trip_resume_guidance else R.string.p2p_start

    /** The guidance runs again, or the trip is over. */
    internal fun forgetPause() {
        pausedFor = null
    }

    /** [paused]: the driver only looks at the routes; false when they chose to stop and keep the trip. */
    @JvmStatic
    fun reopen(paused: Boolean) {
        val routing = RoutingController.get()
        if (!routing.isNavigating) return
        if (VoltAutoStops.ahead().isNotEmpty()) VoltRouteAlternatives.forget()
        VoltTripResume.onKeepRoute()
        pausedFor = if (paused) VoltTripPrep.finishKey() else null
        routing.resetToPlanningStateIfNavigating()
    }
}
