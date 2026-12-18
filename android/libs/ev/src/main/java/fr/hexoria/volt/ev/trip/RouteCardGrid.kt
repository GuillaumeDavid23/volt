package fr.hexoria.volt.ev.trip

/**
 * Layout of the four figures of a route card in the comparison (arrival, charges, level on arrival, energy): one row
 * of four, or a 2 × 2 grid once the system font is enlarged (A3 hybrid responsive checks: at × 1.3 the labels of a
 * four-column row break word by word).
 */
object RouteCardGrid {
    /** System font scale from which the figures go two by two. */
    const val LARGE_FONT_SCALE = 1.3f

    /** Narrowest card, in dp, that still holds four columns at the normal font size. */
    const val MIN_FOUR_COLUMNS_DP = 320

    /** Columns for a card [widthDp] wide at [fontScale]: 4 or 2. */
    fun columns(fontScale: Float, widthDp: Int): Int =
        if (fontScale >= LARGE_FONT_SCALE || widthDp < MIN_FOUR_COLUMNS_DP) 2 else 4
}
