package fr.hexoria.volt.app

import android.util.Log
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RoadDetours
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.UnreachableStop
import kotlin.math.roundToInt

/**
 * Checks of the chargers once the router built (or failed to build) the route through them: a charger with a long
 * road detour, or one the router cannot reach, is left out and the trip planned again from the plan's route
 * ([VoltTripPrep.planAgain]), within the passes [TripPreparation] allows per request.
 */
internal object VoltStopChecks {
    private const val TAG = "VoltTrip"

    private val trip get() = VoltTripPrep
    private val choices get() = VoltDriverChoices.choices

    private fun hasLevel() = trip.batteryInput(trip.finishKey()) is BatteryInput.Use

    /** There is a route and a level to plan again from. */
    fun canPlanAgain(): Boolean = trip.planCorridor != null && hasLevel()

    /**
     * Road validation of the chosen chargers: a stop whose real detour is far beyond the planner's estimate (other
     * carriageway, long exit loop) is left out and the trip planned again. Every new plan is checked, up to
     * [TripPreparation.MAX_DETOUR_PASSES] times per preparation: a replacement can be on the other carriageway too.
     */
    fun badDetours(gen: Int, corridor: RouteCorridor, plan: ChargePlan, placed: List<Double>): Boolean {
        val base = trip.planCorridor ?: return false
        if (!trip.prep.detourCheckAllowed(gen)) return false
        val detours = RoadDetours.perStop(
            plan.stops.map { it.stationOnRoute.routeKm },
            placed,
            base.lengthKm,
            corridor.lengthKm,
        )
        val km = detours.map { it.roundToInt() }
        Log.i(TAG, "road detours km $km, route ${base.lengthKm.roundToInt()} -> ${corridor.lengthKm.roundToInt()} km")
        // A charger the driver chose in place of another stays: they saw its detour.
        val bad = RoadDetours.excessive(detours, plan.stops.map { it.stationOnRoute.detourKm })
            .filterNot { plan.stops[it].stationOnRoute.station.id in choices.pinned }
        if (bad.isEmpty()) return false
        trip.prep.detourReplanned(gen)
        bad.forEach { choices.exclude(plan.stops[it].stationOnRoute.station.id) }
        trip.appContext?.let { VoltDriverChoices.changed(it) }
        if (!hasLevel()) return false
        VoltAcceptedStops.refused(tooLow = false)
        Log.i(TAG, "Leaving out ${bad.size} chargers with a long road detour, planning again")
        trip.prep.replanning(gen)
        trip.notifyChanged()
        return trip.planAgain(gen)
    }

    /**
     * D4 of the planner audit: the route through the chargers cannot be built, even from a clean slate (a charger
     * reached only by roads the trip avoids, « sans autoroute »). The most suspect VoltNav charger is left out and the
     * trip planned again, a few times per request ([TripPreparation.leaveOutUnreachable]), before the trip is reported
     * unreachable. The driver's own stops stay; a charger left out comes back when no feasible plan can do without it
     * ([fr.hexoria.volt.ev.trip.ExclusionRescue]), never on a route already refused
     * ([fr.hexoria.volt.ev.trip.RefusedRoutes]). True when [gen] is being planned again.
     */
    fun leaveOut(gen: Int, plan: ChargePlan): Boolean {
        val i = UnreachableStop.suspect(plan.stops, trip.prep.refused, VoltDriverChoices.keptStops())
            ?: return false
        if (!canPlanAgain()) return false
        if (!trip.prep.leaveOutUnreachable(gen)) return false
        val ids = plan.stops.map { it.stationOnRoute.station.id }
        // One of them was already left out while the stops were put on the route (two points at one place).
        val id = ids.firstOrNull { it in choices.excluded } ?: ids[i]
        VoltAcceptedStops.refused(tooLow = false)
        Log.w(TAG, "Route through the chargers not built: leaving out $id and planning again")
        choices.exclude(id)
        trip.appContext?.let { VoltDriverChoices.changed(it) }
        trip.notifyChanged()
        return trip.planAgain(gen)
    }

    /**
     * The route through the chargers needs the maps [missing], and the driver does without them: the chargers in those
     * regions are left out and the trip planned again. Without it the preparation waited for ever for maps nobody was
     * downloading. False when no such route is being waited for (the trip's own road needs the maps).
     */
    fun withoutMaps(missing: Collection<String>): Boolean {
        val waiting = trip.prep.state as? PrepState.Finalizing ?: return false
        val gen = waiting.generation
        if (!trip.stillAsked(gen)) return false
        val there = waiting.plan.stops.map { it.stationOnRoute.station }
            .filter { MapManager.nativeFindCountry(it.lat, it.lon) in missing }
        if (there.isEmpty()) {
            trip.leaveOutOrGiveUp(gen, waiting.plan)
            return true
        }
        if (!canPlanAgain() || !trip.prep.leaveOutUnreachable(gen)) {
            trip.giveUp(gen)
            return true
        }
        Log.w(TAG, "Leaving out ${there.size} chargers in regions without a map, planning again")
        there.forEach { choices.exclude(it.id) }
        trip.appContext?.let { VoltDriverChoices.changed(it) }
        trip.notifyChanged()
        return trip.planAgain(gen)
    }
}
