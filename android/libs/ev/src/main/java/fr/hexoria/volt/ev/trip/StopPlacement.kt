package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Geo

/** Where a stop away from the route goes among the points still ahead. */
object StopPlacement {
    /**
     * @param points the car, the stops ahead in order, the destination, as latitude to longitude.
     * @return how many of the stops ahead come before [stop], for the shortest way in straight lines.
     */
    fun leastDetour(points: List<Pair<Double, Double>>, stop: Pair<Double, Double>): Int = points.zipWithNext()
        .map { (a, b) -> km(a, stop) + km(stop, b) - km(a, b) }
        .withIndex().minByOrNull { it.value }?.index ?: 0

    private fun km(a: Pair<Double, Double>, b: Pair<Double, Double>) =
        Geo.distanceKm(a.first, a.second, b.first, b.second)
}
