package fr.hexoria.volt.ev.ui

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * When a reading was taken, in the words a driver uses: « À l'instant », « Il y a 15 min », « Aujourd'hui à 10:06 »,
 * « Hier à 10:06 », « Le 16 décembre à 10:06 ». Never « il y a 1680 min ». The app turns it into text with its
 * resources and the device time format; this only decides which form applies.
 */
sealed interface HumanTime {
    /** Less than a minute ago (or a timestamp slightly in the future). */
    data object JustNow : HumanTime

    /** 1 to 59 minutes ago. */
    data class MinutesAgo(val minutes: Int) : HumanTime

    /** Earlier today, at [at] (local time). */
    data class Today(val at: LocalDateTime) : HumanTime

    /** Yesterday, at [at] (local time). */
    data class Yesterday(val at: LocalDateTime) : HumanTime

    /** Another day, at [at]; [otherYear] when the year must be shown too. */
    data class OnDate(val at: LocalDateTime, val otherYear: Boolean) : HumanTime

    companion object {
        private const val MS_PER_MIN = 60_000L
        private const val MINUTES_PER_HOUR = 60L

        /** Form for a reading taken at [atMs], seen at [nowMs] in [zone]. */
        fun of(atMs: Long, nowMs: Long, zone: ZoneId): HumanTime {
            val ageMs = nowMs - atMs
            if (ageMs < MS_PER_MIN) {
                // A future date beyond the clock tolerance is a date, not « just now ».
                if (ageMs >= -MS_PER_MIN) return JustNow
            } else if (ageMs / MS_PER_MIN < MINUTES_PER_HOUR) {
                return MinutesAgo((ageMs / MS_PER_MIN).toInt())
            }
            val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), zone)
            val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMs), zone)
            val days = ChronoUnit.DAYS.between(at.toLocalDate(), now.toLocalDate())
            return when (days) {
                0L -> Today(at)
                1L -> Yesterday(at)
                else -> OnDate(at, at.year != now.year)
            }
        }
    }
}
