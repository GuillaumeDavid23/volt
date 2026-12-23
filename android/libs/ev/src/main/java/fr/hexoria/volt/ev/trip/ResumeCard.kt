package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.DataOrigin
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What the driver reads before resuming a trip: where to, what is left, and the battery when it can be trusted. */
data class ResumeCard(
    val destination: String?,
    /** What the place is (« Bus stop »), for a name that does not say it. */
    val detail: String?,
    val remainingKm: Int?,
    val remainingS: Long?,
    val chargesLeft: Int,
    val battery: Battery?,
    /** The trip was interrupted during a charge: resuming opens it again. */
    val charging: Boolean,
) {
    /** [estimated]: worked out by VoltNav, never shown as a level read on the car. */
    data class Battery(val percent: Int, val estimated: Boolean)

    companion object {
        /** The battery is there only when the preparation will use it without asking ([ResumeLevel.Used]). */
        @JvmStatic
        fun of(s: TripSnapshot, level: ResumeLevel, charging: Boolean): ResumeCard = ResumeCard(
            destination = s.destination.title.trim().ifEmpty { null },
            detail = s.destination.detail?.trim()?.takeIf { it.isNotEmpty() && it != s.destination.title.trim() },
            remainingKm = s.remainingKm?.roundToInt(),
            remainingS = s.remainingS?.roundToLong(),
            chargesLeft = s.chargeStopsLeft,
            battery = (level as? ResumeLevel.Used)?.let {
                Battery(it.socPercent.roundToInt(), it.origin == DataOrigin.ESTIMATED)
            },
            charging = charging,
        )
    }
}
