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
 * @param stale the reading is too old to be used: shown as « Old, to confirm » ([LevelState.OLD_TO_CONFIRM]).
 * @param rangeKm VoltNav's cautious range estimate, or null when the reading is not usable.
 * @param origin where the level comes from, or null without a reading.
 * @param readAtMs when the level was read or typed, or null without a reading.
 * @param offerUpdate whether to offer typing the level (not while a live measure from the car feeds it).
 * @param state the one state the level is shown with, the same on every screen.
 */
data class HomeVehicleSummary(
    val percent: Int?,
    val stale: Boolean,
    val rangeKm: Int?,
    val origin: DataOrigin?,
    val readAtMs: Long?,
    val offerUpdate: Boolean,
    val state: LevelState = LevelState.UNKNOWN,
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
                state = LevelState.of(battery, status),
            )
        }

        private const val MAX_PERCENT = 100
    }
}

/** Layout choices of the home sheet that depend on the text size and the width, not on the data. */
object HomeLayout {
    /** From this font scale on, secondary information leaves the vehicle row (A3 responsive check, font ×1.3). */
    const val LARGE_FONT_SCALE = 1.3f

    /** Below this width in dp, the range estimate leaves the vehicle row: the name keeps the room. */
    const val RANGE_MIN_WIDTH_DP = 360

    /** Widest text of a shortcut chip at font ×1.0, in dp; it grows with the font up to [CHIP_MAX_SCREEN_SHARE]. */
    const val CHIP_TEXT_MAX_DP = 176

    /** A chip never takes more than this share of the screen width, so the next one still shows. */
    const val CHIP_MAX_SCREEN_SHARE = 0.62f

    /** Whether the battery state goes under the level: font ×1.3 below 412 dp, font ×2.0 everywhere. */
    fun stackBattery(fontScale: Float, widthDp: Int): Boolean =
        widthDp * LARGE_FONT_SCALE / fontScale.coerceAtLeast(1f) < STACK_BATTERY_DP

    // 412 dp at font ×1.3 is the narrowest the state fits beside the level (Robolectric captures, 18/12).
    private const val STACK_BATTERY_DP = 412

    /** Whether VoltNav's range estimate fits on the vehicle row next to the name. */
    fun showRange(fontScale: Float, widthDp: Int): Boolean =
        fontScale < LARGE_FONT_SCALE - FONT_SCALE_EPSILON && widthDp >= RANGE_MIN_WIDTH_DP

    /** Widest chip text in dp: « Définir l'adresse » or « < 0,1 km à vol d'oiseau » fit up to font ×2.0. */
    fun chipTextMaxDp(fontScale: Float, widthDp: Int): Int =
        minOf(CHIP_TEXT_MAX_DP * fontScale.coerceAtLeast(1f), widthDp * CHIP_MAX_SCREEN_SHARE).toInt()

    /** Width in dp a shortcut tile of the open sheet needs per unit of font scale, so no word is broken. */
    const val TILE_MIN_DP = 80

    /** Shortcut tiles per row in the open sheet: four when they fit, else two (font ×1.3 on 360 dp, ×2.0). */
    fun tileColumns(fontScale: Float, contentWidthDp: Int): Int =
        if (contentWidthDp >= FOUR * TILE_MIN_DP * fontScale.coerceAtLeast(1f)) FOUR else 2

    private const val FOUR = 4

    // Android stores 1.3 as 1.29999… on some devices.
    private const val FONT_SCALE_EPSILON = 0.01f
}
