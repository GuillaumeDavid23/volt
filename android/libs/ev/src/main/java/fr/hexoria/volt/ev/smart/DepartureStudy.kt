package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.energy.WeatherField

/** The same road left at another time, against the departure asked for. */
data class DepartureOption(val departMs: Long, val figures: RouteFigures, val headline: Headline) {
    /** Leaving then changes something the driver would notice, for better or worse. */
    val matters: Boolean get() = headline != Headline.Equivalent
}

/**
 * Compares departure times. [work] plans the trip for one of them with what is known for that time: the forecast and
 * the declared hours of the chargers. The live traffic is never stretched to another hour.
 */
class DepartureStudy(private val work: (Long) -> RouteFigures) {
    /**
     * Every time of [departures] against [usual], the trip as asked; null when one of them cannot be driven, since
     * nothing true can then be said of them all, or when [wanted] turns false.
     */
    fun compare(usual: RouteFigures, departures: List<Long>, wanted: () -> Boolean = { true }): List<DepartureOption>? =
        departures.map { at ->
            val figures = if (wanted()) work(at) else return null
            if (!figures.feasible) return null
            DepartureOption(at, figures, Headline.of(figures, usual))
        }

    companion object {
        /** Kept before an arrival asked for, for what nobody can foresee. */
        const val MARGIN_S = 10 * 60.0

        private const val HOUR_MS = 3_600_000L
        private const val ROUND_MS = HOUR_MS / 2
        private val LATER_H = listOf(1, 2, 4, 8)

        /** Later departures on the half hour, as long as [weather] tells of both ends of the road at those hours. */
        fun times(fromMs: Long, segments: List<RouteSegment>, totalS: Double, weather: WeatherField?): List<Long> {
            val start = segments.firstOrNull { it.lat.isFinite() } ?: return emptyList()
            val end = segments.last { it.lat.isFinite() }
            return LATER_H.map { (fromMs + it * HOUR_MS + ROUND_MS - 1) / ROUND_MS * ROUND_MS }.takeWhile {
                weather?.at(start.lat, start.lon, it) != null &&
                    weather.at(end.lat, end.lon, it + (totalS * MS).toLong()) != null
            }
        }

        private const val MS = 1000
    }
}
