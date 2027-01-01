package fr.hexoria.volt.app

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.trip.Pruned
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot

/**
 * The charging stops of a trip taken up, checked on its route instead of being planned anew ([VoltTripPrep]). That
 * route is built again whenever the car has moved on, « Démarrer » tapped late included: the same stops are then
 * checked once more, never dropped by a new plan the driver did not ask for. Main thread.
 */
internal object VoltResumedStops {
    /** A trip being resumed: its stops are checked on the rebuilt route before anything is planned again. */
    private var resuming: TripSnapshot? = null

    /** The resumed trip whose stops were last checked, and what for. */
    private var checked: Pair<TripSnapshot, TripKey>? = null

    /** The trip's first route is still to come. */
    val waits: Boolean get() = resuming != null

    /** The stops being checked are a resumed trip's. */
    val checking: Boolean get() = checked != null

    fun start(trip: TripSnapshot) {
        resuming = trip
        checked = null
    }

    /**
     * What [read] says of the level, once the way driven with VoltNav closed is known: what the trip had left then,
     * less the route rebuilt from here to the same place.
     */
    fun <T> onRoute(corridor: RouteCorridor, read: () -> T): T {
        resuming?.remainingKm?.let { VoltSetup.estimate.wayDriven(it - corridor.lengthKm) }
        return read()
    }

    /** The trip whose stops are to be checked for [key]; null when the trip is planned as usual. */
    fun take(key: TripKey): TripSnapshot? {
        val trip = resuming ?: checked?.takeIf { (trip, before) -> key.furtherOn(before) && onRoute(trip) }?.first
        resuming = null
        checked = trip?.let { it to key }
        return trip
    }

    /** Exactly the charging stops [trip] was saved with are still ahead: none replaced, taken off nor planned since. */
    private fun onRoute(trip: TripSnapshot): Boolean =
        VoltAutoStops.ahead().mapNotNullTo(HashSet()) { VoltAutoStops.entry(it)?.stationId } ==
            trip.stopsLeft.mapNotNullTo(HashSet()) { it.chargeId }

    /**
     * What the check of a resumed trip takes off its route: a charge the driver saw planned goes only when the arrival
     * is well above the reserve without it, as the level may be a few points off by now.
     */
    fun spared(pruned: Pruned, planned: List<ChargeStop>, prefs: PlannerPreferences): Pruned {
        val clearly = pruned.check.arrivalSocPercent >= prefs.arrivalMinSocPercent + CLEAR_POINTS
        return if (checking && pruned.changed && !clearly) pruned.sparing(planned) else pruned
    }

    /** Twice what a typed level may drift by before it is asked again. */
    private const val CLEAR_POINTS = 10.0

    /** The guidance started, or the planning was closed. */
    fun settled() {
        checked = null
    }

    fun forget() {
        resuming = null
        checked = null
    }
}
