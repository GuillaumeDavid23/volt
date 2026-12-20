package fr.hexoria.volt.app

import android.util.Log
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.UnreachableStop

/**
 * D4 of the planner audit: the route through the chargers cannot be built, even from a clean slate (a charger reached
 * only by roads the trip avoids, « sans autoroute »). The most suspect VoltNav charger is left out and the trip
 * planned again, a few times per request ([TripPreparation.leaveOutUnreachable]), before the trip is reported
 * unreachable. The driver's own stops stay; a charger left out comes back when no feasible plan can do without it
 * ([fr.hexoria.volt.ev.trip.ExclusionRescue]).
 */
internal object VoltUnreachableStops {
    private const val TAG = "VoltTrip"

    /** True when a charger of [plan] was left out and [gen] is being planned again. */
    fun leaveOut(gen: Int, plan: ChargePlan): Boolean {
        val trip = VoltTripPrep
        val i = UnreachableStop.suspect(plan.stops, VoltDriverChoices.keptStops()) ?: return false
        if (trip.planCorridor == null || trip.batteryInput(trip.finishKey()) !is BatteryInput.Use) return false
        if (!trip.prep.leaveOutUnreachable(gen)) return false
        val id = plan.stops[i].stationOnRoute.station.id
        Log.w(TAG, "Route through the chargers not built: leaving out $id and planning again")
        VoltDriverChoices.choices.exclude(id)
        trip.appContext?.let { VoltDriverChoices.changed(it) }
        trip.notifyChanged()
        return trip.planAgain(gen)
    }
}
