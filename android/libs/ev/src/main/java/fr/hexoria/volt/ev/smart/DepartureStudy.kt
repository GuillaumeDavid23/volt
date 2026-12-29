package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money

/** What a departure time was worked out with. Whatever is missing here is said, never guessed. */
enum class DepartureBasis {
    /** Forecast of the hours of the trip. */
    WEATHER,

    /** Declared opening hours of the chargers, when passing. */
    CHARGER_HOURS,

    /** Charging prices and tolls that change with the hour. */
    PRICES,

    /** The traffic known now, for a departure now only: nobody knows the one of tomorrow. */
    TRAFFIC,
}

/** One departure time and the trip it gives. */
data class DepartureOption(val departMs: Long, val figures: RouteFigures, val basis: Set<DepartureBasis>) {
    val arriveMs: Long get() = figures.option.arrivalMs(departMs)
}

/**
 * Compares departure times. [work] plans the trip for one of them with what is known for that time (weather, hours and
 * prices); the live traffic is never stretched to another hour.
 */
class DepartureStudy(private val basis: (Long) -> Set<DepartureBasis>, private val work: (Long) -> RouteFigures) {
    fun at(departMs: Long) = DepartureOption(departMs, work(departMs), basis(departMs))

    /** Every time in [departures] whose trip keeps the reserves, in the order given; at most [MAX_TIMES]. */
    fun compare(departures: List<Long>): List<DepartureOption> =
        departures.take(MAX_TIMES).map(::at).filter { it.figures.feasible }

    /**
     * The latest departure that arrives by [arriveByMs], [marginS] kept for what nobody can foresee; null when that is
     * before [nowMs], or when the trip cannot be made. The trip changes with the hour: worked out again until it
     * holds.
     */
    fun toArriveBy(arriveByMs: Long, nowMs: Long, marginS: Double = MARGIN_S): DepartureOption? {
        val limit = arriveByMs - (marginS * MS).toLong()
        var depart = limit - (work(nowMs).also { if (!it.feasible) return null }.totalS * MS).toLong()
        repeat(MAX_PASSES) {
            if (depart < nowMs) return at(nowMs).takeIf { it.figures.feasible && it.arriveMs <= limit }
            val option = at(depart)
            if (!option.figures.feasible) return null
            if (option.arriveMs <= limit) return option
            depart -= (option.arriveMs - limit)
        }
        return null
    }

    /**
     * The time worth telling among [options], against the first one: better by [Headline.WORTH_MINUTES] or by a real
     * saving, and not dearer for the minutes it gains. Null when waiting brings nothing.
     */
    fun better(options: List<DepartureOption>): Pair<DepartureOption, Headline>? {
        val first = options.firstOrNull() ?: return null
        return options.drop(1).map { it to Headline.of(it.figures, first.figures) }
            .filter { (_, h) ->
                h is Headline.SavesBoth || (h is Headline.SavesMoney && h.moreMinutes == 0) || freeTime(h)
            }
            .minByOrNull { (o, _) -> o.figures.totalS + eur(o.figures) * TripStyle.SMART.secondsPerEuro }
    }

    private fun freeTime(h: Headline) = h is Headline.SavesTime && h.moreEur == 0.0

    private fun eur(f: RouteFigures) = (f.money.total as? Money.Known)?.eur ?: 0.0

    companion object {
        const val MAX_TIMES = 8
        const val MARGIN_S = 10 * 60.0
        private const val MAX_PASSES = 4
        private const val MS = 1000.0
    }
}
