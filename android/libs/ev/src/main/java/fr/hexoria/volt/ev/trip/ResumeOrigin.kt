package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Geo

/**
 * Whether the route of a resumed trip starts from the car. After a restart the first position may come late, or be
 * the phone's last known one, far behind: guidance started from there would follow a route the car is not on.
 */
object ResumeOrigin {
    enum class Step {
        /** No recent position yet, or the route is being built. */
        WAIT,

        /** Build the route again from the position. */
        REBUILD,

        /** The route starts here: guidance may start. */
        READY,
    }

    /** The current position; [ageMs] since it was measured. */
    data class Fix(val lat: Double, val lon: Double, val ageMs: Long) {
        val isFresh get() = ageMs in AHEAD_MS..FRESH_MS
    }

    /** The route's start; [isPosition]: it is the car's position, not a place. */
    data class Start(val lat: Double, val lon: Double, val isPosition: Boolean)

    /** A receiver gives a position every second: an older one is the last known place. */
    const val FRESH_MS = 10_000L

    /** A position measured a moment after « now » is a rounding of the clocks. */
    private const val AHEAD_MS = -1_000L

    /** Good enough to say that the trip is over or left behind (500 m, [ResumePolicy.ARRIVED_KM]). */
    const val PRECISE_M = 100f

    /** The car drives on while the route and its charging stops are worked out. */
    const val NEAR_KM = 1.0

    /** From the charger itself, not from the restaurant next to it. */
    const val NEAR_CHARGER_KM = 0.05

    /** [mapHasFix]: the map engine knows the position too; it refuses to build a route from it before. */
    @JvmStatic
    fun step(fix: Fix?, start: Start?, mapHasFix: Boolean, building: Boolean, nearKm: Double = NEAR_KM): Step = when {
        fix == null || start == null || building || !mapHasFix || !fix.isFresh -> Step.WAIT
        start.isPosition && Geo.distanceKm(start.lat, start.lon, fix.lat, fix.lon) <= nearKm -> Step.READY
        else -> Step.REBUILD
    }

    /**
     * What [step] becomes once no route was found from the start: nothing while no map covers the car ([carHasMap]),
     * a new route as soon as one does. A failure from a covered place is asked again only from another place.
     */
    @JvmStatic
    fun afterFailure(step: Step, startHasMap: Boolean, carHasMap: Boolean): Step = when {
        !carHasMap -> Step.WAIT
        step == Step.READY && !startHasMap -> Step.REBUILD
        step == Step.READY -> Step.WAIT
        else -> step
    }
}
