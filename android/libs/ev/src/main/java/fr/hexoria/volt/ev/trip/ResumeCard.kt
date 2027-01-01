package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.charge.ChargeSession
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What the driver reads before resuming a trip: where to, what is left, and the battery when it can be trusted. */
data class ResumeCard(
    val destination: String?,
    /** What the place is (« Bus stop »), for a name that does not say it. */
    val detail: String?,
    val remainingKm: Double?,
    val remainingS: Long?,
    val chargesLeft: Int,
    val battery: Battery?,
    /** The charge still open when the trip was interrupted: resuming shows it again. */
    val charge: Charge? = null,
    /** The last sign of the trip: when it was interrupted, to the minute. */
    val interruptedAtMs: Long? = null,
) {
    /** [estimated]: worked out by VoltNav, never shown as a level read on the car. */
    data class Battery(val percent: Int, val estimated: Boolean)

    /** What the driver set, never how far it went: nothing says that the car kept charging while VoltNav was closed. */
    data class Charge(val startedAtMs: Long, val targetPercent: Int)

    companion object {
        /** The battery is there only when the preparation will use it without asking ([ResumeLevel.Used]). */
        @JvmStatic
        fun of(s: TripSnapshot, level: ResumeLevel, charge: ChargeSession? = null): ResumeCard = ResumeCard(
            destination = s.destination.title.trim().ifEmpty { null },
            detail = s.destination.detail?.trim()?.takeIf { it.isNotEmpty() && it != s.destination.title.trim() },
            remainingKm = s.remainingKm,
            remainingS = s.remainingS?.roundToLong(),
            chargesLeft = s.chargeStopsLeft,
            // With a charge open, any level but one read on the car is from before or during it: no longer true.
            battery = (level as? ResumeLevel.Used)?.takeIf { charge == null || it.origin == DataOrigin.MEASURED }?.let {
                Battery(it.socPercent.roundToInt(), it.origin == DataOrigin.ESTIMATED)
            },
            charge = charge?.let { Charge(it.startMs, it.targetSoc.roundToInt()) },
            interruptedAtMs = s.lastActivityMs,
        )
    }
}
