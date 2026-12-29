package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.cost.Money

/**
 * One route the router found, with what the energy model of the selected vehicle says of it.
 *
 * @param energy litres or kWh: compared only between routes of the same vehicle, when the price is unknown.
 * @param minorKm length on the smallest roads (residential, unclassified, tracks), null when the map did not say.
 * @param tolledKm null when the map did not say.
 */
data class EconomyCandidate(
    val timeS: Double,
    val distanceKm: Double,
    val energy: Double,
    val cost: Money,
    val minorKm: Double?,
    val tolledKm: Double?,
    val uTurns: Int = 0,
)

/**
 * The route of the « economic » profile among those already computed: the one that really costs this vehicle less,
 * under limits that keep it a natural route. It saves energy by driving calmer roads, never by leaving them for
 * small ones to gain a few cents. Limits set with the routing thread before any measure, to confirm on its bench.
 */
object EconomyChoice {
    const val MAX_TIME_RATIO = 1.10
    const val MAX_EXTRA_S = 15 * 60.0
    const val MAX_DISTANCE_RATIO = 1.25
    const val MAX_EXTRA_MINOR_KM = 0.5
    const val MIN_SAVING_SHARE = 0.05
    const val MIN_SAVING_EUR = 0.5

    /** Under this a tolled length is a map artefact ([fr.hexoria.volt.ev.cost.RouteCostQuote]). */
    private const val TOLL_NOISE_KM = 0.2

    /**
     * Index of the route to show instead of [recommended], or [recommended] itself when none is clearly cheaper.
     * A route whose small roads or tolls are unknown never replaces it.
     */
    @JvmStatic
    fun pick(routes: List<EconomyCandidate>, recommended: Int): Int {
        val reference = routes.getOrNull(recommended) ?: return recommended
        return routes.indices
            .filter { it != recommended && natural(routes[it], reference) && saves(routes[it], reference) }
            .minByOrNull { routes[it].energy } ?: recommended
    }

    private fun natural(c: EconomyCandidate, r: EconomyCandidate): Boolean {
        val minor = c.minorKm ?: return false
        val timely = c.timeS <= r.timeS * MAX_TIME_RATIO && c.timeS - r.timeS <= MAX_EXTRA_S
        val short = c.distanceKm <= r.distanceKm * MAX_DISTANCE_RATIO
        val calm = minor <= (r.minorKm ?: 0.0) + MAX_EXTRA_MINOR_KM && c.uTurns <= r.uTurns
        // A toll is not part of the energy cost: a route that adds one is not cheaper, whatever it saves.
        val noNewToll = (c.tolledKm ?: Double.MAX_VALUE) <= (r.tolledKm ?: 0.0) + TOLL_NOISE_KM
        return timely && short && calm && noNewToll
    }

    private fun saves(c: EconomyCandidate, r: EconomyCandidate): Boolean {
        if (!c.energy.isFinite() || !r.energy.isFinite() || r.energy <= 0.0) return false
        if (c.energy > r.energy * (1 - MIN_SAVING_SHARE)) return false
        val (cost, reference) = c.cost to r.cost
        return cost !is Money.Known || reference !is Money.Known || reference.eur - cost.eur >= MIN_SAVING_EUR
    }
}
