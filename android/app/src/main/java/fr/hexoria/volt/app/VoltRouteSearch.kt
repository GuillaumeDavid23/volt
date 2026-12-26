package fr.hexoria.volt.app

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController

/**
 * Whether the router still searches the other routes of the one on screen: it shows the first one at once and brings
 * the others several seconds later, so the panel says that more is coming. Main thread only.
 */
object VoltRouteSearch : RoutingController.RouteBuiltListener {
    private const val DIRECT_TRIP_POINTS = 2

    /** The router looks for no other route beyond this distance as the crow flies (index_router.cpp). */
    private const val MAX_KM = 300.0
    private var searching = false

    /** The destination whose search ended without another route. */
    private var noneFor: String? = null

    /** Never while driving: the start of the navigation ends the search without a word. */
    @JvmStatic
    fun isSearching(): Boolean = searching && RoutingController.get().isPlanning

    /** The search is over and the trip has one route. Not said of a trip too long to be searched. */
    fun foundNone(): Boolean = noneFor != null && noneFor == VoltTripPrep.finishKey() && !isSearching()

    fun init() = RoutingController.get().addRouteBuiltListener(this)

    /** The direct route opens the search, which goes on while VoltNav adds its chargers; a driver's stop has none. */
    override fun onRouteBuilt() {
        val c = RoutingController.get()
        val direct = Framework.nativeGetRoutePoints().size == DIRECT_TRIP_POINTS
        if (direct) noneFor = null
        searching = (direct || searching) && c.isPlanning && c.isVehicleRouterType && !c.isFollowingTrack &&
            VoltRouteAlternatives.offered().size == 1
    }

    override fun onRouteFailed(resultCode: Int) {
        searching = false
    }

    override fun onRouteVariantsReady() {
        searching = false
        val variants = VoltRouteAlternatives.offered()
        noneFor = VoltTripPrep.finishKey().takeIf { variants.size == 1 && variants.first().facts.distanceKm < MAX_KM }
    }
}
