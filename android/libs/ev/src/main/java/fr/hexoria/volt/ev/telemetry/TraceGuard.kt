package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.Geo

/** One position of a guided trip. */
data class TracePoint(val timeMs: Long, val lat: Double, val lon: Double, val fields: Map<String, Any?>)

/**
 * Hides where a detailed trace starts, ends and passes near a private place, on the phone, before anything is written.
 *
 * - A position within [radiusKm] of a private place (Home, Work) never carries coordinates.
 * - Nor do those before the car is [radiusKm] away from the start, whatever that place is.
 * - The last ones wait in memory until the car is [radiusKm] further: at the end of the trip those still waiting lose
 *   their coordinates, at a charger as anywhere else: the choice screen promises it without exception.
 *
 * Every position is given to [out], with or without its coordinates: speeds stay useful for the energy.
 * Not covered: a private place never saved in VoltNav and passed by in the middle of a trip.
 */
class TraceGuard(private val radiusKm: Double = RADIUS_KM, private val out: (TracePoint, visible: Boolean) -> Unit) {
    private var hidden: List<Pair<Double, Double>> = emptyList()
    private var start: Pair<Double, Double>? = null
    private var leftStart = false
    private val waiting = ArrayDeque<TracePoint>()

    fun begin(privatePlaces: List<Pair<Double, Double>>) {
        finish()
        hidden = privatePlaces
        start = null
        leftStart = false
    }

    fun add(p: TracePoint) {
        val from = start ?: (p.lat to p.lon).also { start = it }
        if (!leftStart && !near(p, from)) leftStart = true
        if (!leftStart || isHidden(p)) {
            out(p, false)
            return
        }
        waiting.addLast(p)
        while (waiting.isNotEmpty() && !near(waiting.first(), p.lat to p.lon)) out(waiting.removeFirst(), true)
        if (waiting.size > MAX_WAITING) out(waiting.removeFirst(), false)
    }

    fun finish() {
        waiting.forEach { out(it, false) }
        waiting.clear()
    }

    private fun isHidden(p: TracePoint) = hidden.any { near(p, it) }

    private fun near(p: TracePoint, place: Pair<Double, Double>) =
        Geo.distanceKm(p.lat, p.lon, place.first, place.second) <= radiusKm

    companion object {
        const val RADIUS_KM = 0.5

        /** An hour at one position a second: a long stop in a jam must not grow without limit. */
        const val MAX_WAITING = 3_600
    }
}
