package fr.hexoria.volt.app

import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumeStart
import fr.hexoria.volt.ev.trip.TripKey

/**
 * Starts the guidance of a resumed trip by itself, once its route is ready from the car's position. Never when the
 * level must be given or no plan reaches the destination: the driver decides. Everything is checked again when the
 * start runs, a moment after it was decided: the trip may have been closed or replaced meanwhile ([ResumeStart]).
 */
internal object VoltResumeStart {
    private const val TAG = "VoltTrip"
    private val permission = ResumeStart()

    /** Replaced by JVM tests: the trip as planned now ([ResumeStart.planOf]), null without route points. */
    internal var planKey: () -> String? = {
        VoltTripPrep.finishKey()?.let { finish ->
            val vehicle = VoltTripPrep.appContext?.let { VoltGarage.selected(it)?.id }
            ResumeStart.planOf(vehicle, VoltAutoStops.userStops().map { TripKey.place(it.mLat, it.mLon) }, finish)
        }
    }

    fun allow(tripId: String, plan: String, byHand: Boolean = false) =
        permission.allow(tripId, plan, SystemClock.elapsedRealtime(), byHand)

    fun revoke() = permission.revoke()

    /** @return true while a resumed trip still waits to start its guidance. */
    fun tryStart(): Boolean {
        val permitted = permitted() ?: return false
        if (ready(permitted)) VoltTripPrep.main.post(::start)
        return true
    }

    private fun start() {
        val permitted = permitted() ?: return
        if (!ready(permitted)) return
        revoke()
        Log.i(TAG, "Resumed trip ready: starting guidance")
        RoutingController.get().start()
    }

    private fun permitted(): ResumeStart.Permission? {
        if (RoutingController.get().isNavigating) revoke()
        val permitted = permission.of(VoltTripResume.resumedTripId(), planKey(), SystemClock.elapsedRealtime())
        // A charge is open: the car is at the charger, only the driver starts.
        if (permitted?.byHand == false && VoltTripResume.isCharging()) {
            revoke()
            return null
        }
        return permitted
    }

    private fun ready(permitted: ResumeStart.Permission): Boolean {
        val c = RoutingController.get()
        // By itself in a vehicle only; a tap on « Start » is kept whatever the means of transport.
        val means = permitted.byHand || c.isVehicleRouterType
        if (!c.isPlanning || !c.isBuilt || !means) return false
        val prepared = !VoltTripPrep.applies() || VoltTripPrep.prep.state is PrepState.Ready ||
            (permitted.byHand && VoltTripPrep.canStart())
        // From the car only: until its position is known the route still starts at the trip's origin (VoltTripResume).
        return prepared && VoltTripResume.routeStartsHere()
    }
}
