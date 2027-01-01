package fr.hexoria.volt.ev.nav

/** What the guidance can honestly show now: an instruction is only shown as current in [LIVE]. */
enum class GuidanceSignal {
    LIVE,

    /** In a car park, beside the route: it is kept, its instructions start again on the next street. */
    CAR_PARK,

    /** The car left the route and another one is being computed. */
    RECALCULATING,

    /** The car left the route and no other one was found yet; the engine tries again further on. */
    OFF_ROUTE,

    /** No position any more: every figure is the one of the last fix. */
    POSITION_LOST,
    ;

    companion object {
        /**
         * @param hasInstruction the router knows a next maneuver; it has none as soon as the car left the route.
         * @param followingTrack a recorded track is followed: leaving it is not computed again, and has its own words.
         */
        fun of(
            positionLost: Boolean,
            hasInstruction: Boolean,
            building: Boolean,
            followingTrack: Boolean,
            inCarPark: Boolean = false,
        ) = when {
            positionLost -> POSITION_LOST
            hasInstruction || followingTrack -> LIVE
            inCarPark -> CAR_PARK
            building -> RECALCULATING
            else -> OFF_ROUTE
        }
    }
}
