package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.refuel.LocalTime

/**
 * The `horaires` field of the IRVE file as operators write it: « 24/7 », « Mo-Fr 08:00-12:00,Mo-Fr 14:00-18:00 »,
 * « Mo,Fr,Sa 08:00-18:00 », « Lu 08:30-12:15; Ma-Di 08:30-19:30 », « 1: 06:00-23:59 ». Declared hours, never a proof
 * that the charger can be reached: what cannot be read is unknown, never open nor closed.
 */
object ChargerHours {
    private const val DAYS = 7
    private const val ALWAYS = "24/7"
    private const val MIN_PER_H = 60
    private const val MIDNIGHT = 24 * MIN_PER_H

    /** « 23:57 », « 23:59 » : written for midnight. */
    private const val NEARLY_MIDNIGHT = MIDNIGHT - 5
    private val ENGLISH = listOf("mo", "tu", "we", "th", "fr", "sa", "su")
    private val FRENCH = listOf("lu", "ma", "me", "je", "ve", "sa", "di")
    private val RULE = Regex("(.*?)\\s*:?\\s*(\\d{1,2})[:h](\\d{2})\\s*-\\s*(\\d{1,2})[:h](\\d{2})")
    private val ALL_DAYS = (0 until DAYS).toSet()
    private val HOLIDAYS = listOf("ph", "sh")

    /** Open the whole time from [at] for [stayS] seconds; null when the hours are missing or unreadable. */
    @JvmStatic
    fun isOpen(hours: String?, at: LocalTime, stayS: Double = 0.0): Boolean? {
        val week = week(hours) ?: return null
        return isOpen(week, at) && isOpen(week, at.plusSeconds(stayS))
    }

    /** The ranges of the day of [at] in minutes, empty when closed all day; null when unknown. */
    @JvmStatic
    fun dayRanges(hours: String?, at: LocalTime): List<Pair<Int, Int>>? =
        week(hours)?.get(at.weekday - 1)?.map { it.first to it.second % (MIDNIGHT + 1) }?.sortedBy { it.first }

    /** Open at any hour of any day, as nearly every public charger. */
    @JvmStatic
    fun isAlways(hours: String?): Boolean =
        week(hours)?.all { day -> day.any { it.first == 0 && it.second >= MIDNIGHT } } == true

    private fun isOpen(week: List<List<Pair<Int, Int>>>, at: LocalTime): Boolean {
        val today = week[at.weekday - 1]
        val yesterday = week[(at.weekday + DAYS - 2) % DAYS]
        return today.any { (from, to) -> at.minute >= from && (to < from || at.minute < to) } ||
            yesterday.any { (from, to) -> to < from && at.minute < to }
    }

    /** Seven days from Monday. Hours after midnight end before they start, « 18:00-02:00 ». */
    private fun week(hours: String?): List<List<Pair<Int, Int>>>? {
        val text = hours?.trim()?.lowercase()?.replace('–', '-').orEmpty()
        if (text == ALWAYS) return List(DAYS) { listOf(0 to MIDNIGHT) }
        val parts = text.split(',', ';').map { it.trim() }
            .filterNot { part -> part.isEmpty() || HOLIDAYS.any { part.startsWith(it) } }
        return Week().takeIf { w -> parts.all(w::add) }?.days()
    }

    /** Reads the parts one after the other: the days of one hold for the hours that follow without any. */
    private class Week {
        private val ranges = List(DAYS) { LinkedHashSet<Pair<Int, Int>>() }
        private var current = emptySet<Int>()

        /** « Mo,Fr,Sa 08:00-18:00 » : the first days wait for the hours of the last one. */
        private var waiting = emptySet<Int>()

        /** False when [part] cannot be read: nothing is then known of the whole week. */
        fun add(part: String): Boolean {
            val rule = RULE.matchEntire(part)
            val named = days(rule?.groupValues?.get(1) ?: part) ?: return false
            waiting = waiting + named
            if (rule == null) return true
            if (waiting.isNotEmpty()) current = waiting
            waiting = emptySet()
            val range = range(rule.groupValues.drop(2).map { it.toInt() }) ?: return false
            // Hours without any day are those of every day.
            current.ifEmpty { ALL_DAYS }.forEach { ranges[it].add(range) }
            return true
        }

        fun days(): List<List<Pair<Int, Int>>>? =
            if (waiting.isNotEmpty() || ranges.all { it.isEmpty() }) null else ranges.map { it.toList() }
    }

    /** From hour, minute, hour, minute. */
    private fun range(v: List<Int>): Pair<Int, Int>? {
        val from = v[0] * MIN_PER_H + v[1]
        val until = v[2] * MIN_PER_H + v[3]
        if (maxOf(v[1], v[3]) >= MIN_PER_H || maxOf(from, until) > MIDNIGHT) return null
        val to = if (until == 0 || until >= NEARLY_MIDNIGHT) MIDNIGHT else until
        return if (from == to) null else from to to
    }

    /** « mo-fr », « lu », « 1 »; empty without any day, null when it is something else. */
    private fun days(text: String): Set<Int>? {
        if (text.isBlank()) return emptySet()
        val ends = text.split('-').map { day(it.trim()) ?: return null }
        if (ends.size > 2) return null
        val length = (ends.last() - ends.first() + DAYS) % DAYS
        return (0..length).map { (ends.first() + it) % DAYS }.toSet()
    }

    private fun day(text: String): Int? {
        val number = text.toIntOrNull()
        if (number != null) return (number - 1).takeIf { it in 0 until DAYS }
        // « mon », « sam », « lundi » too: two letters tell the day in both languages.
        val name = text.takeIf { t -> t.all { it.isLetter() } }?.take(2)
        return ENGLISH.indexOf(name).takeIf { it >= 0 } ?: FRENCH.indexOf(name).takeIf { it >= 0 }
    }
}

/** When the car passes along a plan: driving, detours and charges before each point, from the time of departure. */
class PassingTimes(
    private val route: List<RouteSegment>,
    private val stops: List<ChargeStop>,
    private val prefs: PlannerPreferences,
) {
    /** The clock at [km] of the route; null when the plan has no time of departure. */
    fun at(km: Double): LocalTime? {
        val from = prefs.departure ?: return null
        var left = km
        var seconds = 0.0
        for (s in route) {
            if (left <= 0) break
            seconds += minOf(left, s.lengthKm) / s.speedKmh * S_PER_H
            left -= s.lengthKm
        }
        val before = stops.filter { it.stationOnRoute.routeKm < km }
        return from.plusSeconds(
            seconds + before.sumOf { it.chargeTimeS + it.stationOnRoute.detourS(prefs.detourSpeedKmh) },
        )
    }

    /** Declared closed when the car would be there, for a charge of [stayS] seconds. Unknown hours are not closed. */
    fun closed(on: StationOnRoute, stayS: Double = USUAL_CHARGE_S): Boolean {
        val hours = on.station.hours ?: return false
        return at(on.routeKm)?.let { ChargerHours.isOpen(hours, it, stayS) } == false
    }

    /** [stops] with the time the car gets to each. */
    fun timed(): List<ChargeStop> = stops.map { it.copy(arrivalAt = at(it.stationOnRoute.routeKm)) }

    companion object {
        /** A charge on the road, when its length is not known yet. */
        const val USUAL_CHARGE_S = 20 * 60.0
        private const val S_PER_H = 3600.0
    }
}
