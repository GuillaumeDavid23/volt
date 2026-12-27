package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.routing.RoutingController

/**
 * The car's position when it is not the phone's: plugged in while the driver walks away
 * ([VoltLevelQuestions.parkedAt]). Only the guidance and the resumed route use it; the map outside guidance, the speed
 * on the car screen and the question of whether the car left always follow the phone.
 */
object VoltCarPosition {
    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        LocationHelper.setEngineLocationFilter { forEngine(app, it) }
    }

    internal fun forEngine(context: Context, location: Location): Location {
        if (!RoutingController.get().isNavigating) return location
        return parked(context, location) ?: location
    }

    /** The last known position of the car, null when there is none. */
    fun last(context: Context): Location? =
        MwmApplication.from(context).locationHelper.savedLocation?.let { parked(context, it) ?: it }

    /** Whether [location], from [last], is the charger's and not the phone's. */
    fun isParked(context: Context, location: Location): Boolean =
        MwmApplication.from(context).locationHelper.savedLocation?.let { it !== location } ?: false

    private fun parked(context: Context, phone: Location): Location? {
        val (lat, lon) = VoltLevelQuestions.parkedAt(context, phone) ?: return null
        // As fresh as the phone's: the car has not moved since.
        return Location(phone).apply {
            latitude = lat
            longitude = lon
            speed = 0f
            removeBearing()
        }
    }
}
