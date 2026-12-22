// The java.time calls of the shared files (UTC only), for the native targets.
@file:Suppress("PackageDirectoryMismatch", "unused")

package java.time

import java.time.format.DateTimeFormatter

class Instant private constructor(private val epochMs: Long) {
    fun toEpochMilli() = epochMs

    fun atOffset(@Suppress("UNUSED_PARAMETER") offset: ZoneOffset) = OffsetDateTime(epochMs)

    companion object {
        fun ofEpochMilli(ms: Long) = Instant(ms)

        fun parse(text: String) = Instant(kotlin.time.Instant.parse(text).toEpochMilliseconds())
    }
}

object ZoneOffset {
    val UTC = this
}

/** Civil date of an instant in UTC (algorithm of Howard Hinnant, days_from_civil). */
class OffsetDateTime(private val epochMs: Long) {
    val year: Int
    val monthValue: Int
    val dayOfMonth: Int
    val hour: Int
    val minute: Int
    val dayOfYear: Int

    init {
        val days = epochMs.floorDiv(DAY_MS)
        val ms = epochMs.mod(DAY_MS)
        val z = days + 719_468
        val era = z.floorDiv(146_097L)
        val doe = z.mod(146_097L)
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        dayOfMonth = (doy - (153 * mp + 2) / 5 + 1).toInt()
        monthValue = (if (mp < 10) mp + 3 else mp - 9).toInt()
        year = (yoe + era * 400 + if (monthValue <= 2) 1 else 0).toInt()
        val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        dayOfYear = CUMULATED[monthValue - 1] + dayOfMonth + if (leap && monthValue > 2) 1 else 0
        hour = (ms / 3_600_000).toInt()
        minute = (ms / 60_000 % 60).toInt()
    }

    fun toInstant() = Instant.ofEpochMilli(epochMs)

    companion object {
        private const val DAY_MS = 86_400_000L
        private val CUMULATED = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)

        private val REPORT = Regex("(\\d{4}-\\d\\d-\\d\\d) (\\d\\d:\\d\\d:\\d\\d(?:\\.\\d{1,9})?)([+-]\\d\\d:\\d\\d)")

        /** Only the format of the charge point reports. */
        fun parse(text: String, formatter: DateTimeFormatter): OffsetDateTime {
            require(formatter.pattern == "yyyy-MM-dd HH:mm:ss[.S]xxx") { "Unsupported format ${formatter.pattern}" }
            val (date, time, offset) = requireNotNull(REPORT.matchEntire(text)) { "Not a date: $text" }.destructured
            return OffsetDateTime(Instant.parse("${date}T$time$offset").toEpochMilli())
        }
    }
}

class ZoneId private constructor() {
    companion object {
        private val PARIS = ZoneId()

        fun of(id: String): ZoneId {
            require(id == "Europe/Paris") { "Unsupported time zone $id" }
            return PARIS
        }
    }
}

/** A date whose midnight is taken in Paris: summer time from the last Sunday of March to the last one of October. */
class LocalDate private constructor(private val utcMidnightMs: Long) {
    fun atStartOfDay(@Suppress("UNUSED_PARAMETER") zone: ZoneId) = StartOfDay(utcMidnightMs)

    class StartOfDay(private val utcMidnightMs: Long) {
        fun toInstant(): Instant {
            val year = OffsetDateTime(utcMidnightMs).year
            // The clock changes at 01:00 UTC on these Sundays, after their midnight.
            val summer = utcMidnightMs > lastSunday(year, "03") && utcMidnightMs <= lastSunday(year, "10")
            return Instant.ofEpochMilli(utcMidnightMs - (if (summer) 2 else 1) * HOUR_MS)
        }

        private fun lastSunday(year: Int, month: String): Long {
            val last = Instant.parse("${year.toString().padStart(4, '0')}-$month-31T00:00:00Z").toEpochMilli()
            val dayOfWeek = (last / DAY_MS + 4).mod(7L) // 0 = Sunday, 1970-01-01 was a Thursday
            return last - dayOfWeek * DAY_MS
        }
    }

    companion object {
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS

        fun parse(text: String): LocalDate {
            require(text.length == 10) { "Not a date: $text" }
            return LocalDate(Instant.parse("${text}T00:00:00Z").toEpochMilli())
        }
    }
}
