package fr.hexoria.volt.ev.notification

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin

/**
 * Electric-vehicle information that may be shown in notifications. Nothing posts these yet: this is the contract the
 * future notifications (next charge, arrival at a charger, range, battery alerts) must go through, so that the rules
 * of [EvNotificationPolicy] apply to all of them.
 *
 * [origin] is where the battery value behind the event comes from, and [readingTimestampMs] when it was read.
 */
sealed interface EvNotificationEvent {
    val origin: DataOrigin
    val readingTimestampMs: Long

    /** Planned charging stop ahead. [arrivalSocPercent] is always a model output. */
    data class NextChargingStop(
        val stationName: String,
        val distanceText: String?,
        val arrivalSocPercent: Int?,
        override val origin: DataOrigin,
        override val readingTimestampMs: Long,
    ) : EvNotificationEvent

    /** The car is about to reach a planned charger. Availability is never known for sure (see CHARGING_DATA.md). */
    data class ArrivingAtCharger(
        val stationName: String,
        override val origin: DataOrigin,
        override val readingTimestampMs: Long,
    ) : EvNotificationEvent

    /** Remaining range; always an estimate, even from a measured SoC. */
    data class RangeEstimate(
        val rangeKm: Int,
        override val origin: DataOrigin,
        override val readingTimestampMs: Long,
    ) : EvNotificationEvent

    /** Low or critical battery, from the battery reading itself. */
    data class BatteryAlert(
        val level: Level,
        val socPercent: Int,
        override val origin: DataOrigin,
        override val readingTimestampMs: Long,
    ) : EvNotificationEvent {
        enum class Level { LOW, CRITICAL }
    }
}

/** How a shown value must be labelled. */
enum class EvValueLabel {
    /** Read from the car just now: shown as is. */
    MEASURED,

    /** Computed by Volt: prefixed with "≈" or "estimated". */
    ESTIMATED,

    /** Debug builds only: prefixed with "[SIMULATION]". */
    SIMULATED,
}

sealed interface EvNotificationDecision {
    data class Show(val label: EvValueLabel) : EvNotificationDecision

    data class Hide(val reason: Reason) : EvNotificationDecision

    enum class Reason {
        /** Simulator data in a production build. */
        SIMULATED_IN_PRODUCTION,

        /** Reading older than [BatteryState.DEFAULT_MAX_AGE_MS]. */
        STALE,
    }
}

/**
 * The only gate between EV data and a notification.
 *
 * - Simulated values never reach a production build.
 * - Stale readings are hidden rather than shown with an old value.
 * - Values derived by a model (range, SoC at a future point) are labelled estimated even when the input SoC was
 *   measured.
 */
object EvNotificationPolicy {
    fun decide(event: EvNotificationEvent, nowMs: Long, allowSimulated: Boolean): EvNotificationDecision {
        if (event.origin == DataOrigin.SIMULATED && !allowSimulated) {
            return EvNotificationDecision.Hide(EvNotificationDecision.Reason.SIMULATED_IN_PRODUCTION)
        }
        if (nowMs - event.readingTimestampMs > BatteryState.DEFAULT_MAX_AGE_MS) {
            return EvNotificationDecision.Hide(EvNotificationDecision.Reason.STALE)
        }
        val label = when {
            event.origin == DataOrigin.SIMULATED -> EvValueLabel.SIMULATED

            event.origin == DataOrigin.ESTIMATED || event.origin == DataOrigin.MANUAL || event.isModelOutput() ->
                EvValueLabel.ESTIMATED

            else -> EvValueLabel.MEASURED
        }
        return EvNotificationDecision.Show(label)
    }

    private fun EvNotificationEvent.isModelOutput(): Boolean = when (this) {
        is EvNotificationEvent.NextChargingStop -> arrivalSocPercent != null
        is EvNotificationEvent.RangeEstimate -> true
        is EvNotificationEvent.ArrivingAtCharger -> false
        is EvNotificationEvent.BatteryAlert -> false
    }
}
