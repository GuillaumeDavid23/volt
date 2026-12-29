package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import kotlin.math.max
import kotlin.math.min

/**
 * How the driver wants to travel, as time: everything a trip costs is turned into the seconds the driver would give to
 * avoid it, so one figure ranks the routes and each term can be explained. The money terms are those of
 * [fr.hexoria.volt.ev.charge.ChargeStrategy] (chosen by Guillaume for the chargers); the others were compared on the
 * public trips of docs/volt/BENCHMARK_PLANIFICATEUR.md.
 *
 * @param secondsPerEuro time given to save one euro: 120 s is 30 € an hour, 600 s is 6 €.
 * @param secondsPerMinorKm what a kilometre of residential street or lane costs beyond its driving time.
 * @param maxExtraShare with [freeExtraS] and [maxExtraS], how much longer than the fastest route the recommended one
 * may be: at least [freeExtraS], then this share, never more than [maxExtraS].
 * @param kmPerEuro small roads accepted beyond the engine's route, for each euro surely saved.
 */
@Suppress("LongParameterList")
enum class TripStyle(
    val secondsPerEuro: Double,
    val secondsPerMinorKm: Double,
    val secondsPerCountryKm: Double,
    val secondsPerTurn: Double,
    val secondsPerStop: Double,
    private val freeExtraS: Double,
    private val maxExtraShare: Double,
    private val maxExtraS: Double,
    val kmPerEuro: Double,
) {
    /** Door to door, whatever it costs, but not a full toll for a minute or two. */
    FAST(30.0, 0.0, 0.0, 0.0, 0.0, 5 * MIN, 0.05, 15 * MIN, 0.0),

    /** The default: a compromise nobody has to set up. */
    SMART(120.0, 30.0, 0.0, 0.0, 3 * MIN, 10 * MIN, 0.25, 45 * MIN, 0.5),

    /** The cheapest trip, energy, charges and tolls together, as long as it stays a reasonable one. */
    ECONOMY(600.0, 15.0, 0.0, 0.0, 1 * MIN, 10 * MIN, 0.75, 90 * MIN, 0.5),

    /** Main roads, few junctions, few stops. */
    COMFORT(60.0, 120.0, 30.0, 8.0, 7 * MIN, 10 * MIN, 0.20, 45 * MIN, 0.0),
    ;

    /** Longest recommended trip, when the fastest takes [fastestS]. */
    fun longestS(fastestS: Double): Double = fastestS + min(maxExtraS, max(freeExtraS, fastestS * maxExtraShare))

    companion object {
        /** From a saved name; the default for anything else. */
        fun of(name: String?): TripStyle = entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: SMART
    }
}

private const val MIN = 60.0

/**
 * What the driver refuses, whatever the style: true constraints, null for none. A figure nobody knows does not satisfy
 * a limit on it: an unknown toll may be above the budget.
 *
 * @param maxTotalEur indicative: the total holds estimates, so a route over it is only marked.
 */
data class TripLimits(
    val avoidTolls: Boolean = false,
    val maxExtraMin: Int? = null,
    val maxTollEur: Double? = null,
    val maxTotalEur: Double? = null,
    val minArrivalPercent: Double? = null,
    val maxStops: Int? = null,
    val avoidSmallRoads: Boolean = false,
) {
    val none: Boolean get() = this == TripLimits()

    enum class Kind { TOLLS, EXTRA_TIME, TOLL_BUDGET, TOTAL_BUDGET, ARRIVAL, STOPS, SMALL_ROADS }

    /** What [route] does not respect; [fastestS] is the time of the fastest route proposed. */
    @Suppress("CyclomaticComplexMethod")
    fun brokenBy(route: RouteFigures, fastestS: Double): Set<Kind> = buildSet {
        if (avoidTolls && route.tolled != false) add(Kind.TOLLS)
        if (maxExtraMin != null && route.totalS > fastestS + maxExtraMin * MIN) add(Kind.EXTRA_TIME)
        if (maxTollEur != null && over(route.money.toll.money, maxTollEur)) add(Kind.TOLL_BUDGET)
        if (maxTotalEur != null && over(route.money.total, maxTotalEur)) add(Kind.TOTAL_BUDGET)
        val arrival = route.option.arrivalSocPercent
        if (minArrivalPercent != null && route.consumedKwh != null && (arrival ?: 0.0) < minArrivalPercent) {
            add(Kind.ARRIVAL)
        }
        if (maxStops != null && route.stopCount > maxStops) add(Kind.STOPS)
        if (avoidSmallRoads && (route.roads?.minorKm ?: Double.MAX_VALUE) > SMALL_ROADS_KM) add(Kind.SMALL_ROADS)
    }

    private fun over(money: Money, limit: Double): Boolean = money !is Money.Known || money.eur > limit

    companion object {
        /** Leaving home and reaching the door always takes a street or two. */
        const val SMALL_ROADS_KM = 3.0
    }
}
