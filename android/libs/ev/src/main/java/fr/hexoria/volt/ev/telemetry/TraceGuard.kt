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
 *   their coordinates. Only when the trip ends at a planned public charger are they kept: reaching chargers is what
 *   the trace is for.
 *
 * Every position is given to [out], with or without its coordinates: speeds stay useful for the energy.
 * Not covered: a private place never saved in VoltNav and passed by in the middle of a trip.
 */
class TraceGuard(private val radiusKm: Double = RADIUS_KM, private val out: (TracePoint, visible: Boolean) -> Unit) {
    private var hidden: List<Pair<Double, Double>> = emptyList()
    private var chargers: List<Pair<Double, Double>> = emptyList()
    private var start: Pair<Double, Double>? = null
    private var leftStart = false
    private val waiting = ArrayDeque<TracePoint>()

    fun begin(privatePlaces: List<Pair<Double, Double>>) {
        finish()
        hidden = privatePlaces
        chargers = emptyList()
        start = null
        leftStart = false
    }

    /** Chargers of the current plan; they can change on the way. */
    fun plannedChargers(places: List<Pair<Double, Double>>) {
        chargers = places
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
        val last = waiting.lastOrNull() ?: return
        val atCharger = chargers.any { Geo.distanceKm(last.lat, last.lon, it.first, it.second) <= AT_CHARGER_KM }
        waiting.forEach { out(it, atCharger) }
        waiting.clear()
    }

    private fun isHidden(p: TracePoint) = hidden.any { near(p, it) }

    private fun near(p: TracePoint, place: Pair<Double, Double>) =
        Geo.distanceKm(p.lat, p.lon, place.first, place.second) <= radiusKm

    companion object {
        const val RADIUS_KM = 0.5
        const val AT_CHARGER_KM = 0.15

        /** An hour at one position a second: a long stop in a jam must not grow without limit. */
        const val MAX_WAITING = 3_600
    }
}
