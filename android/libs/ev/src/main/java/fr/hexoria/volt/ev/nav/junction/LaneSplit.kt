package fr.hexoria.volt.ev.nav.junction

/**
 * How the lanes before the fork share out: [route] of the [total] lanes go with the route, [other] with the other road.
 * A lane that serves both is counted twice.
 */
data class LaneSplit(val total: Int, val route: Int, val other: Int) {
    companion object {
        private const val MAX_LANES = 8

        /**
         * Null as soon as the lanes of the map do not agree with the fork: the view then shows the shape of the roads
         * without any lane, and never a guessed one.
         */
        fun of(data: JunctionData): LaneSplit? {
            if (data.lanes.isEmpty()) return counted(data)
            val lanes = data.lanes
            if (data.lanesBefore != 0 && data.lanesBefore != lanes.size) return null
            if (lanes.size !in 2..MAX_LANES) return null
            // From the side of the fork: the lanes of the route come first, without a hole.
            val ordered = if (data.side == ForkSide.LEFT) lanes else lanes.reversed()
            val taken = ordered.takeWhile { it.taken != null }
            if (taken.isEmpty() || ordered.count { it.taken != null } != taken.size) return null
            // A lane that is not ours but is painted with our way: the marks speak of another place.
            // A lane without mark goes on: only the lanes that leave are marked then.
            val ways = taken.mapNotNull { it.taken }.toSet()
            val left = ordered.drop(taken.size)
            if (left.any { lane -> lane.ways.any { it in ways } }) return null

            val shared = taken.count { it.ways.size > 1 }
            // Only the lane next to the other road can serve both.
            if (shared > 1 || (shared == 1 && taken.last().ways.size == 1)) return null
            val other = left.size + shared
            return if (other == 0) null else LaneSplit(lanes.size, taken.size, other)
        }

        /**
         * No arrow in the map, but the lanes of both roads add up to those before the fork: each lane has one way.
         * With one lane more after the fork, the map does not tell which one splits: nothing is said then.
         */
        private fun counted(data: JunctionData): LaneSplit? {
            val other = data.others.singleOrNull { it.startsAtFork } ?: return null
            if (other.joins || data.route.lanes == 0 || other.lanes == 0) return null
            val total = data.route.lanes + other.lanes
            if (total != data.lanesBefore || total > MAX_LANES) return null
            return LaneSplit(total, data.route.lanes, other.lanes)
        }
    }
}
