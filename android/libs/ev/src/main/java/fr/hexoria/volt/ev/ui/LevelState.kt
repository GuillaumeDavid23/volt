package fr.hexoria.volt.ev.ui

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.TelemetryStatus

/**
 * The one state a battery level is shown with, on every screen (home, level entry, garage, trip preparation,
 * vehicle dashboard). An old reading is always [OLD_TO_CONFIRM], whatever its origin: an old typed level is never
 * shown as a current measure.
 */
enum class LevelState {
    /** Fresh measure read over OBD2. */
    MEASURED_OBD2,

    /** Fresh value read from the car by another channel (display only). */
    MEASURED_CAR,

    /** Typed by the driver, still recent. */
    MANUAL,

    /** Computed by VoltNav, never a measure. */
    ESTIMATED,

    /** Test simulator, never a measure. */
    SIMULATED,

    /** Too old or too uncertain to be used: to confirm. */
    OLD_TO_CONFIRM,

    /** No level at all. */
    UNKNOWN,
    ;

    /** Whether the level must be drawn as a warning (not a fresh measure). */
    val warn: Boolean get() = this != MEASURED_OBD2 && this != MEASURED_CAR

    companion object {
        /** From one telemetry snapshot: [battery] and [status] must come from the same `VoltVehicle.snapshot`. */
        fun of(battery: BatteryState?, status: TelemetryStatus): LevelState = when {
            battery == null -> UNKNOWN
            status == TelemetryStatus.STALE -> OLD_TO_CONFIRM
            battery.origin == DataOrigin.MEASURED && battery.source != TelemetrySource.OBD2 -> MEASURED_CAR
            else -> fresh(battery.origin)
        }

        /** State of a level known to be fresh and usable, by its origin (a usable measure comes from OBD2). */
        fun fresh(origin: DataOrigin): LevelState = when (origin) {
            DataOrigin.SIMULATED -> SIMULATED
            DataOrigin.MANUAL -> MANUAL
            DataOrigin.ESTIMATED -> ESTIMATED
            DataOrigin.MEASURED -> MEASURED_OBD2
        }
    }
}
