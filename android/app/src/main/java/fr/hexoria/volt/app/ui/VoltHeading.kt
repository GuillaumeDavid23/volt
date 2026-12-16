package fr.hexoria.volt.app.ui

import android.location.Location
import android.os.Build
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.nav.HeadingPolicy

/** Keeps the map from spinning while the car is stopped during guidance (see HeadingPolicy). */
object VoltHeading {
    @JvmStatic
    fun install() {
        LocationHelper.setBearingFilter(::bearing)
    }

    private fun bearing(location: Location): Float {
        val routing = RoutingController.get()
        val carGuidance = routing.isNavigating && routing.lastRouterType == Router.Vehicle
        val accuracy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.hasBearingAccuracy()) {
            location.bearingAccuracyDegrees
        } else {
            null
        }
        return HeadingPolicy.bearingFor(
            bearing = if (location.hasBearing()) location.bearing else null,
            speedMps = if (location.hasSpeed()) location.speed else null,
            bearingAccuracyDeg = accuracy,
            carGuidance = carGuidance,
        ) ?: NO_BEARING
    }

    private const val NO_BEARING = -1f
}
