package fr.hexoria.volt.ev.trip

/**
 * Real road detour of each charging stop, read from the route actually built through them. The planner only knows
 * a straight-line estimate; a charger on the other carriageway or behind a long exit loop can cost much more. With
 * the stops at [plannedKm] on the route without them (length [plannedLengthKm]) and at [finalKm] on the route
 * through them (length [finalLengthKm]), the extra distance gained between stop i and the next one is stop i's
 * detour.
 */
object RoadDetours {
    /** Tolerated beyond the planner's estimate before a stop counts as a bad detour. */
    const val SLACK_KM = 6.0

    /** Never flag a detour shorter than this. */
    const val MIN_FLAGGED_KM = 8.0

    fun perStop(
        plannedKm: List<Double>,
        finalKm: List<Double>,
        plannedLengthKm: Double,
        finalLengthKm: Double,
    ): List<Double> {
        require(plannedKm.size == finalKm.size) { "${plannedKm.size} planned stops, ${finalKm.size} placed" }
        val shift = plannedKm.indices.map { finalKm[it] - plannedKm[it] } + (finalLengthKm - plannedLengthKm)
        return plannedKm.indices.map { shift[it + 1] - shift[it] + if (it == 0) shift[0] else 0.0 }
    }

    /** Indexes of the stops whose real detour is clearly beyond [estimatedKm]. */
    fun excessive(detoursKm: List<Double>, estimatedKm: List<Double>): List<Int> = detoursKm.indices.filter {
        detoursKm[it] > maxOf(estimatedKm[it] + SLACK_KM, MIN_FLAGGED_KM)
    }
}
