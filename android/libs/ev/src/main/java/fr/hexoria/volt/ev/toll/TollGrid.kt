package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.garage.TollClass

/** When a toll is paid, on French clocks. [day] is the day of the week, Monday 1; [month] and [dayOfMonth] from 1. */
data class TollMoment(val year: Int, val month: Int, val dayOfMonth: Int, val day: Int, val minute: Int) {
    val holiday: Boolean get() = FrenchHolidays.isHoliday(year, month, dayOfMonth)

    companion object {
        const val SATURDAY = 6
        const val SUNDAY = 7
    }
}

/** A place where a toll is paid, or where a ticket is taken. */
data class TollStation(val name: String, val road: String, val kind: Kind) {
    enum class Kind {
        /** Entry and exit ramp. */
        RAMP,

        /** Barrier or free-flow gantry across the motorway: a car driving through can end a stretch and start one. */
        BARRIER,

        /** Ramp whose published position may lie on the motorway itself: passing by is no proof of leaving it. */
        LOOSE_RAMP,
    }
}

/** Prices of the published grids and the position of their stations (`toll_tariffs.json`, [TollTariffFile]). */
class TollGrid internal constructor(
    val stations: List<TollStation>,
    internal val gates: List<Gate>,
    private val tables: List<Table>,
    private val timed: List<Timed>,
    private val varying: List<Varying>,
) {
    /** One lane, or one carriageway, of a station; a route passing within [toleranceM] of it goes through. */
    internal class Gate(val lat: Double, val lon: Double, val station: Int, val toleranceM: Double)

    /** One operator's grid. Prices in euro cents by toll class, -1 when the grid gives none. */
    internal class Table(
        val source: String,
        val validFromMs: Long,
        val closed: Map<Long, IntArray>,
        val open: Map<Int, IntArray>,
    )

    /** Another price of an open station at some [hours]. */
    internal class Timed(val station: Int, val hours: Hours, val cents: IntArray)

    /** Stations whose exit toll changes at some [hours], by amounts not in the grids. */
    internal class Varying(val stations: Set<Int>, val hours: Hours)

    /** Days and minutes of the day; a period may end after midnight (minute above 1440). Null: every one. */
    internal class Hours(val days: Days?, val minutes: List<IntRange>?, val dates: ClosedRange<String>?) {
        enum class Days { WORK, REST }

        operator fun contains(at: TollMoment): Boolean {
            val dayFits = when (days) {
                null -> true
                Days.WORK -> at.day < TollMoment.SATURDAY && !at.holiday
                Days.REST -> at.day == TollMoment.SUNDAY || at.holiday
            }
            val date = "${two(at.month)}-${two(at.dayOfMonth)}"
            return dayFits && (dates == null || date in dates) &&
                (minutes == null || minutes.any { at.minute in it || at.minute + MINUTES_PER_DAY in it })
        }

        private fun two(n: Int) = n.toString().padStart(2, '0')
    }

    internal class Price(val eur: Double, val source: String, val varies: Boolean = false)

    /** Toll of the open [station], paid whatever the way before; null when no grid gives it. */
    internal fun open(station: Int, tollClass: TollClass, departMs: Long, at: TollMoment?): Price? {
        val (table, cents) = find(departMs) { it.open[station] } ?: return null
        val now = timed.firstOrNull { it.station == station && at != null && at in it.hours }?.cents ?: cents
        return price(now, tollClass, table)
    }

    /** Toll between the two stations of a closed system; the grids are the same both ways. */
    internal fun closed(from: Int, to: Int, tollClass: TollClass, departMs: Long, at: TollMoment?): Price? {
        val (table, cents) = find(departMs) { it.closed[key(from, to)] } ?: return null
        return price(cents, tollClass, table, varying.any { to in it.stations && at != null && at in it.hours })
    }

    private fun find(departMs: Long, row: (Table) -> IntArray?): Pair<Table, IntArray>? =
        tables.filter { it.validFromMs <= departMs }.firstNotNullOfOrNull { t -> row(t)?.let { t to it } }

    private fun price(cents: IntArray, tollClass: TollClass, table: Table, varies: Boolean = false): Price? =
        cents[tollClass.ordinal].takeIf { it > 0 }?.let { Price(it / CENTS, table.source, varies) }

    companion object {
        private const val CENTS = 100.0
        private const val MINUTES_PER_DAY = 1440
        private const val HALF = 32

        internal fun key(a: Int, b: Int): Long = (minOf(a, b).toLong() shl HALF) or maxOf(a, b).toLong()
    }
}

/** National public holidays, on which the operators apply their Sunday prices. */
internal object FrenchHolidays {
    private val FIXED = setOf(1 to 1, 5 to 1, 5 to 8, 7 to 14, 8 to 15, 11 to 1, 11 to 11, 12 to 25)

    /** Easter Monday, Ascension Day and Whit Monday, in days after Easter Sunday. */
    private val AFTER_EASTER = listOf(1, 39, 50)

    fun isHoliday(year: Int, month: Int, day: Int): Boolean =
        (month to day) in FIXED || dayOfYearFromMarch(month, day) - easterFromMarch(year) in AFTER_EASTER

    /** Days since 1 March, 1 for 1 March; meaningful from March to August, where the moving holidays are. */
    private fun dayOfYearFromMarch(month: Int, day: Int): Int =
        if (month < MARCH) -1 else MONTH_STARTS.getOrElse(month - MARCH) { FAR } + day

    /** Easter Sunday (anonymous Gregorian computus), counted as [dayOfYearFromMarch]. */
    @Suppress("MagicNumber")
    private fun easterFromMarch(year: Int): Int {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        return h + l - 7 * m + 22
    }

    private const val MARCH = 3
    private const val FAR = 1000
    private val MONTH_STARTS = listOf(0, 31, 61, 92)
}
