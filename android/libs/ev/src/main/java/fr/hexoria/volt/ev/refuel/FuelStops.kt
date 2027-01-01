package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.fuel.PriceAge
import fr.hexoria.volt.ev.garage.FuelType

/** When the car gets to a point of the route: day of the week (1 Monday to 7 Sunday), minute of the day. */
data class LocalTime(val weekday: Int, val minute: Int) {
    fun plusSeconds(s: Double): LocalTime {
        val total = (weekday - 1) * MIN_PER_DAY + minute + (s / S_PER_MIN).toInt()
        val inWeek = ((total % MIN_PER_WEEK) + MIN_PER_WEEK) % MIN_PER_WEEK
        return LocalTime(inWeek / MIN_PER_DAY + 1, inWeek % MIN_PER_DAY)
    }

    internal companion object {
        const val MIN_PER_DAY = 1440
        const val MIN_PER_WEEK = 7 * MIN_PER_DAY
        const val S_PER_MIN = 60
    }
}

/** The stations of the common price file along a route, as [RefuelAdvisor] reads them. */
object FuelStops {
    /** Leaving the road for a station further than this is not a detour any more. */
    private const val CORRIDOR_KM = 3.0

    /** On the way to a station: towns and slip roads. */
    const val DETOUR_KMH = 50.0

    /**
     * Stations selling a fuel the vehicle of [r] runs on, near the route, placed on it. They travel as
     * [StationOnRoute] so that the router checks their real access exactly as it does for a charger
     * ([fr.hexoria.volt.ev.StationAccess]).
     */
    @JvmStatic
    fun along(corridor: RouteCorridor, prices: FuelPrices, r: RefuelAdvisor.Request): List<StationOnRoute> {
        val codes = RefuelAdvisor.accepted(r.copy(need = FuelNeed.BREAKDOWN))
            .map { FuelCode.of(it) }.toSet()
        return corridor.stationsAlong(
            { lat, lon, radius -> prices.stationsNear(lat, lon, radius, codes).map(::place) },
            CORRIDOR_KM,
        )
    }

    private fun place(s: FuelStation) = ChargingStation(
        id = s.id,
        name = s.brand.orEmpty(),
        lat = s.lat,
        lon = s.lon,
        maxPowerKw = 0.0,
        connectors = emptySet(),
        source = "fuel",
        town = s.city,
    )

    /**
     * @param drivenKm where the car is on the route.
     * @param nowS UTC, for the age of the prices.
     * @param toll null when the route is not to be checked for tolls.
     * @param arrival time at the station's clock after some km from the car, for the opening hours.
     */
    @JvmStatic
    @Suppress("LongParameterList")
    fun of(
        along: List<StationOnRoute>,
        prices: FuelPrices,
        drivenKm: Double,
        nowS: Long,
        toll: TollCheck? = null,
        arrival: (Double) -> LocalTime,
    ): List<FuelStop> {
        val byId = prices.stations.associateBy { it.id }
        return along.filter { it.routeKm > drivenKm }.mapNotNull { on ->
            byId[on.station.id]?.let { s ->
                stop(s, on, on.routeKm - drivenKm, nowS, arrival).copy(tollUnknown = toll?.mayPay(s, on) == true)
            }
        }
    }

    private fun stop(s: FuelStation, on: StationOnRoute, km: Double, nowS: Long, arrival: (Double) -> LocalTime) =
        FuelStop(
            id = s.id,
            name = listOfNotNull(s.brand, s.city.ifEmpty { null }).joinToString(", ").ifEmpty { null },
            kmAhead = km,
            detourKm = on.detourKm,
            detourS = on.detourS(DETOUR_KMH),
            sold = FuelType.entries.filter { f -> FuelCode.of(f).let { s.sells(it) && !s.isOutOf(it) } }.toSet(),
            prices = pumps(s, nowS) { it in COMPARED },
            oldPrices = pumps(s, nowS) { it == PriceAge.OLD },
            open = if (s.payAtPump24h) true else s.openingHours?.let { OpeningHours.isOpen(it, arrival(km)) },
            brand = s.brand,
            brandTrust = s.brandConfidence,
            supermarket = s.supermarket,
            cardPump24h = s.payAtPump24h,
            hours = s.openingHours?.let { OpeningHours.dayRanges(it, arrival(km)) },
            lat = s.lat,
            lon = s.lon,
            // The position is given to 100 m at best: the side of a motorway cannot be read from it.
            accessToConfirm = on.accessToConfirm || on.farSide,
        )

    /**
     * Whether a stop means leaving a tolled motorway. The map gives the tolled length of a route, not where it is: a
     * stretch driven at motorway speed on such a route is taken as tolled, and what the exit changes is unknown.
     *
     * @param tolledKm of the whole route; null when the map says nothing, which is not "none".
     */
    class TollCheck(private val corridor: RouteCorridor, private val tolledKm: Double?) {
        internal fun mayPay(s: FuelStation, on: StationOnRoute): Boolean =
            tolledKm != 0.0 && !s.motorway && speedAt(on.routeKm) >= MOTORWAY_KMH

        private fun speedAt(km: Double): Double {
            var end = 0.0
            return corridor.segments.firstOrNull { s ->
                end += s.lengthKm
                end >= km
            }?.speedKmh ?: 0.0
        }

        private companion object {
            const val MOTORWAY_KMH = 100.0
        }
    }

    private val COMPARED = setOf(PriceAge.FRESH, PriceAge.RECENT)

    private fun pumps(s: FuelStation, nowS: Long, keep: (PriceAge) -> Boolean): Map<FuelType, PumpPrice> =
        FuelType.entries.mapNotNull { f ->
            val price = s.prices[FuelCode.of(f)] ?: return@mapNotNull null
            val age = PriceAge.of(price, nowS)
            if (keep(age)) f to PumpPrice(price.perLitre, price.updatedEpochS, age == PriceAge.FRESH) else null
        }.toMap()
}

/** The opening hours of the price file: « Mo-Fr 06:00-12:00,14:00-19:00; Sa 08:00-12:00; Su off » or « 24/7 ». */
object OpeningHours {
    private val DAYS = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
    private const val ALWAYS = "24/7"
    private const val MIN_PER_H = 60
    private const val LAST_MINUTE = 24 * MIN_PER_H

    /** Null when the text says nothing sure about that moment: an unread rule is not a closed station. */
    @JvmStatic
    fun isOpen(hours: String, at: LocalTime): Boolean? {
        if (hours.trim() == ALWAYS) return true
        var known = false
        for (rule in hours.split(';').map { it.trim() }.filter { it.isNotEmpty() }) {
            val days = days(rule.substringBefore(' ')) ?: return null
            val ranges = ranges(rule.substringAfter(' ', "")) ?: return null
            val yesterday = (at.weekday + DAYS.size - 2) % DAYS.size + 1
            // « 18:00-02:00 » runs into the next day.
            if (yesterday in days && ranges.any { it.first > it.second && at.minute < it.second }) return true
            if (at.weekday !in days) continue
            known = true
            if (ranges.any { (from, to) ->
                    if (from <=
                        to
                    ) {
                        at.minute in from until to
                    } else {
                        at.minute >= from
                    }
                }
            ) {
                return true
            }
        }
        return if (known) false else null
    }

    /**
     * The hours in force at that moment, in minutes of the day, « 18:00-02:00 » ending before it starts; empty when
     * closed that day, null when the text says nothing sure.
     */
    @JvmStatic
    fun dayRanges(hours: String, at: LocalTime): List<Pair<Int, Int>>? {
        if (hours.trim() == ALWAYS) return listOf(0 to LAST_MINUTE)
        val rules = hours.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { rule ->
            val days = days(rule.substringBefore(' ')) ?: return null
            days to (ranges(rule.substringAfter(' ', "")) ?: return null)
        }
        val yesterday = (at.weekday + DAYS.size - 2) % DAYS.size + 1
        val sinceYesterday = rules.filter { yesterday in it.first }.flatMap { it.second }
            .filter { it.first > it.second && at.minute < it.second }
        if (sinceYesterday.isNotEmpty()) return sinceYesterday
        return rules.filter { at.weekday in it.first }.ifEmpty { return null }.flatMap { it.second }
    }

    /** « 06:00-12:00, 14:00-19:30 »; null for all day long, and when there is nothing to write. */
    @JvmStatic
    fun text(ranges: List<Pair<Int, Int>>): String? = ranges.takeUnless { it.isEmpty() || isAllDay(it) }
        ?.sortedBy { it.first }?.joinToString(", ") { (from, to) -> "${clock(from)}-${clock(to)}" }

    @JvmStatic
    fun isAllDay(ranges: List<Pair<Int, Int>>): Boolean = ranges.any { it.first == 0 && it.second >= LAST_MINUTE - 1 }

    private fun clock(minute: Int): String =
        "${minute / MIN_PER_H}".padStart(2, '0') + ":" + "${minute % MIN_PER_H}".padStart(2, '0')

    private fun days(text: String): Set<Int>? {
        val out = HashSet<Int>()
        for (part in text.split(',')) {
            val ends = part.split('-').map { DAYS.indexOf(it) + 1 }
            if (ends.size > 2 || ends.any { it == 0 }) return null
            var day = ends.first()
            out += day
            while (day != ends.last()) {
                day = day % DAYS.size + 1
                out += day
            }
        }
        return out
    }

    private fun ranges(text: String): List<Pair<Int, Int>>? {
        if (text == "off") return emptyList()
        return text.split(',').map { r ->
            val ends = r.split('-').map { minute(it) ?: return null }
            if (ends.size != 2) return null
            ends[0] to ends[1]
        }
    }

    private fun minute(text: String): Int? {
        val h = text.substringBefore(':').trim().toIntOrNull() ?: return null
        val m = text.substringAfter(':', "").trim().toIntOrNull() ?: return null
        return h * MIN_PER_H + m
    }
}
