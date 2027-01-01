package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.TripMemory
import fr.hexoria.volt.ev.energy.TripTarget
import fr.hexoria.volt.ev.trip.TripKey

/** What the trip showed of the consumption ([TripMemory]) outlives a change of stops, and VoltNav itself. */
internal object VoltTripMemory {
    private const val KEY = "volt_trip_energy"
    private const val SAVE_EVERY_MS = 30_000L

    fun install(context: Context) {
        val app = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val memories = VoltVehicle.tripMemories
        memories.last = TripMemory.decode(prefs.getString(KEY, null))
        memories.target = { target(app) }
        var savedAtMs = 0L
        memories.onChange = { memory ->
            if (memory.atMs - savedAtMs !in 0..<SAVE_EVERY_MS) {
                savedAtMs = memory.atMs
                prefs.edit { putString(KEY, memory.encode()) }
            }
        }
    }

    private fun target(app: Context): TripTarget? {
        val vehicle = VoltGarage.selected(app)?.id ?: return null
        val controller = RoutingController.get()
        // Without a trip there may be no native core yet either ([VoltAppStart.beforeCore]).
        val onTrip = controller.isNavigating || controller.isPlanning
        // As [VoltTripResume.guidance]: JVM tests that only change the vehicle have no core at all.
        val points = if (onTrip) runCatching { VoltTripResume.routePoints() }.getOrNull() else null
        val finish = points?.lastOrNull { it.mPointType == RouteMarkType.Finish }
        return TripTarget(vehicle, finish?.let { TripKey.place(it.mLat, it.mLon) })
    }
}
