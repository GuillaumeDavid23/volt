package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.api.RequestType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.obd.ArrivalCheckRecorder
import fr.hexoria.volt.ev.nav.ArrivalMark

/**
 * FB-029: when the router finishes the trip, the navigation service cancels routing, which also removes the
 * destination flag. The destination is then shown again as a pin with its place page (map back in exploration,
 * "Route" button to start again). The pin is removed as soon as another route is built, so it never sits on the
 * map during the next trip, its intermediate stops or its charging stops.
 *
 * Not on Android Auto: a place page opened there plans the route to its place at once, so the trip just finished came
 * back in planning, again after each « Démarrer ».
 */
object VoltArrival {
    private val main = Handler(Looper.getMainLooper())
    private var markShown = false
    private var listening = false

    /** Called just before the navigation service cancels routing on arrival. */
    fun onRouteFinished(context: Context) {
        VoltTripResume.onArrived()
        ArrivalCheckRecorder.onArrived()
        val end = RoutingController.get().endPoint ?: return
        val url = ArrivalMark.url(end.lat, end.lon, end.title)
        // After the cancel that follows this call in the same main-thread task.
        main.post {
            if (RoutingController.get().isNavigating || RoutingController.get().isPlanning) return@post
            if (MwmApplication.from(context).displayManager.isCarDisplayUsed) return@post
            if (Framework.nativeParseAndSetApiUrl(url) == RequestType.MAP) {
                Map.executeMapApiRequest()
                markShown = true
                listenForNextRoute()
            }
        }
    }

    private fun listenForNextRoute() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener {
            if (markShown) {
                markShown = false
                Framework.nativeClearApiPoints()
            }
        }
    }
}
