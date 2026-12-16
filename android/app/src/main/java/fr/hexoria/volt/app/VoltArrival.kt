package fr.hexoria.volt.app

import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.api.RequestType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.ArrivalMark

/**
 * FB-029: when the router finishes the trip, the navigation service cancels routing, which also removes the
 * destination flag. The destination is then shown again as a pin with its place page (map back in exploration,
 * "Route" button to start again).
 */
object VoltArrival {
    private val main = Handler(Looper.getMainLooper())

    /** Called just before the navigation service cancels routing on arrival. */
    fun onRouteFinished() {
        val end = RoutingController.get().endPoint ?: return
        val url = ArrivalMark.url(end.lat, end.lon, end.title)
        // After the cancel that follows this call in the same main-thread task.
        main.post {
            if (RoutingController.get().isNavigating || RoutingController.get().isPlanning) return@post
            if (Framework.nativeParseAndSetApiUrl(url) == RequestType.MAP) Map.executeMapApiRequest()
        }
    }
}
