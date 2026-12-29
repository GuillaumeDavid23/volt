package fr.hexoria.volt.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState

/**
 * The chargers the driver said yes to after a charge, while the guidance waits for the route through them
 * ([VoltGuidanceReturn]). They are checked as they were proposed ([estimator]); when one still cannot be kept, the
 * driver is told which, what takes its place and why ([swap]), until they start or close the trip. Main thread.
 */
internal object VoltAcceptedStops {
    /** [old] was accepted and [new] is planned in its place; [tooLow] on battery, otherwise no good way there. */
    data class Swap(val old: ChargingStation, val new: ChargingStation, val tooLow: Boolean)

    private var accepted: List<ChargingStation> = emptyList()
    private var acceptedAtMs: Long? = null
    private var tooLow: Boolean? = null

    var swap: Swap? = null
        private set

    fun accept(stations: List<ChargingStation>) {
        forget()
        accepted = stations
        acceptedAtMs = SystemClock.elapsedRealtime()
    }

    fun forget() {
        accepted = emptyList()
        acceptedAtMs = null
        tooLow = null
        swap = null
    }

    /**
     * The energy of the plans and checks of the trip prepared. The car that was guided a moment ago is not a parked
     * one: its cabin was warmed again in the check only, and a charger just accepted was refused for it.
     */
    fun estimator(): EnergyConsumptionEstimator {
        val usual = VoltVehicle.planningEstimator()
        val inUse = acceptedAtMs?.let { SystemClock.elapsedRealtime() - it <= IN_USE_MS } == true
        return if (inUse) usual.goingOnAt(System.currentTimeMillis()) else usual
    }

    /** The accepted stops are not kept; only the first reason is about them, the next ones are about other plans. */
    fun refused(tooLow: Boolean) {
        if (accepted.isNotEmpty() && this.tooLow == null) this.tooLow = tooLow
    }

    /** The [check] of the stops failed ([otherRoad]: not the road they were planned on): the trip is planned again. */
    fun refused(check: PlanCheckResult, otherRoad: Boolean) {
        val floor = if (check.feasible) "above" else "under"
        Log.i(
            TAG,
            "Route check short by ${check.shortfallPercent} points, $floor the floor (other road: $otherRoad), " +
                "planning again",
        )
        refused(tooLow = true)
    }

    /** The preparation changed: once ready, the chargers are the accepted ones or the driver is told. */
    fun judge(state: PrepState) {
        val planned = (state as? PrepState.Ready)?.plan?.stops?.map { it.stationOnRoute.station } ?: return
        // Told as long as that charger is there: another one now is the driver's own choice.
        if (swap != null) return if (planned.none { it.id == swap?.new?.id }) forget() else Unit
        val ids = accepted.map { it.id }
        val old = accepted.firstOrNull { a -> planned.none { it.id == a.id } }
        val new = planned.firstOrNull { it.id !in ids }
        val why = tooLow
        swap = if (old != null && new != null && why != null) Swap(old, new, why) else null
    }

    /** For the panel of the phone. */
    fun text(context: Context): String? = swap?.let {
        val why = if (it.tooLow) R.string.volt_replan_swapped_battery else R.string.volt_replan_swapped_route
        context.getString(why, name(context, it.old), name(context, it.new))
    }

    /** The same, short, for the car's screen. */
    fun inCar(context: Context): String? = swap?.let {
        val why = if (it.tooLow) R.string.volt_car_prep_swapped_battery else R.string.volt_car_prep_swapped_route
        context.getString(why, name(context, it.old), name(context, it.new))
    }

    private fun name(context: Context, s: ChargingStation) =
        ChargerNames.readable(s) ?: context.getString(R.string.volt_charger_generic_name)

    private const val TAG = "VoltTrip"
    private const val IN_USE_MS = 10 * 60_000L
}
