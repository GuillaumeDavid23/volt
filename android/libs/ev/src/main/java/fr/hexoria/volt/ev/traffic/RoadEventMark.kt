package fr.hexoria.volt.ev.traffic

/** How the map draws a [RoadEvent], the same on Android and iOS. [code] is the value of `TrafficEvent::Kind` in C++. */
enum class RoadEventMark(val code: Int) {
    CLOSURE(0),
    ACCIDENT(1),
    CONGESTION(2),
    ROADWORKS(3),
    LANES(4),
    HAZARD(5),
    ;

    companion object {
        /** Null for information without a danger or a delay at a place: it stays out of the map. */
        fun of(event: RoadEvent): RoadEventMark? = if (event.closed) CLOSURE else ofCategory(event.category)

        private fun ofCategory(category: String): RoadEventMark? = when (category) {
            "accident" -> ACCIDENT
            "queue" -> CONGESTION
            "works" -> ROADWORKS
            "lanes" -> LANES
            "obstruction", "weather", "conditions", "winter" -> HAZARD
            else -> null
        }

        /** The value of `TrafficEvent::State` in C++, or null when the event must not be drawn. */
        fun stateCode(shown: RoadEventShown): Int? = when (shown) {
            RoadEventShown.CONFIRMED -> 0
            RoadEventShown.UNCONFIRMED -> 1
            RoadEventShown.PLANNED -> 2
            RoadEventShown.STALE -> 3
            RoadEventShown.HIDDEN -> null
        }
    }
}
