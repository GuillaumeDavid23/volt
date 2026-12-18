package fr.hexoria.volt.ev.ui

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TelemetryStatus
import kotlin.math.roundToInt

/**
 * What the home vehicle card may show, from one telemetry snapshot. Nothing is made up: no level without a reading,
 * no range without a usable reading, and the origin of the level (typed, estimated, simulated, measured) always goes
 * with it.
 *
 * @param percent level to show, or null when VoltNav has no reading.
 * @param stale the reading is too old to be used: shown with « ? ».
 * @param rangeKm VoltNav's cautious range estimate, or null when the reading is not usable.
 * @param origin where the level comes from, or null without a reading.
 * @param readAtMs when the level was read or typed, or null without a reading.
 * @param offerUpdate whether to offer typing the level (not while a live measure from the car feeds it).
 */
data class HomeVehicleSummary(
    val percent: Int?,
    val stale: Boolean,
    val rangeKm: Int?,
    val origin: DataOrigin?,
    val readAtMs: Long?,
    val offerUpdate: Boolean,
) {
    companion object {
        fun of(
            battery: BatteryState?,
            status: TelemetryStatus,
            rangeKm: Double?,
            measured: Boolean,
        ): HomeVehicleSummary {
            val stale = battery != null && status == TelemetryStatus.STALE
            return HomeVehicleSummary(
                percent = battery?.socPercent?.roundToInt()?.coerceIn(0, MAX_PERCENT),
                stale = stale,
                rangeKm = rangeKm?.takeIf { battery != null && !stale && it.isFinite() && it >= 0 }?.roundToInt(),
                origin = battery?.origin,
                readAtMs = battery?.timestampMs,
                offerUpdate = !measured,
            )
        }

        private const val MAX_PERCENT = 100
    }
}

/** Layout choices of the home sheet that depend on the text size and the width, not on the data. */
object HomeLayout {
    /** From this font scale on, the vehicle actions are stacked (A3 hybrid responsive check, font ×1.3). */
    const val STACK_FONT_SCALE = 1.3f

    /** Below this width in dp, two actions side by side truncate their labels even at the default font size. */
    const val STACK_WIDTH_DP = 340

    fun stackActions(fontScale: Float, widthDp: Int): Boolean =
        fontScale >= STACK_FONT_SCALE - FONT_SCALE_EPSILON || widthDp < STACK_WIDTH_DP

    // Android stores 1.3 as 1.29999… on some devices.
    private const val FONT_SCALE_EPSILON = 0.01f
}
