package fr.hexoria.volt.app

import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumeStart

/**
 * Starts the guidance of a resumed trip by itself, once its route is ready from the car's position. Never when the
 * level must be given or no plan reaches the destination: the driver decides. Everything is checked again when the
 * start runs, a moment after it was decided: the trip may have been closed or replaced meanwhile ([ResumeStart]).
 */
internal object VoltResumeStart {
    private const val TAG = "VoltTrip"
    private val permission = ResumeStart()

    /** Engine call, replaced by JVM tests: the planned destination ([fr.hexoria.volt.ev.trip.TripKey.place]). */
    internal var finishKey: () -> String? = { VoltTripPrep.finishKey() }

    fun allow(tripId: String, finish: String, byHand: Boolean = false) =
        permission.allow(tripId, finish, SystemClock.elapsedRealtime(), byHand)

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
        return permission.of(VoltTripResume.resumedTripId(), finishKey(), SystemClock.elapsedRealtime())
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
