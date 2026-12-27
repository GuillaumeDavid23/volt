package fr.hexoria.volt.app.ui.home

import android.content.res.Configuration
import android.os.Bundle
import app.organicmaps.MwmActivity

/**
 * The main menu of the map ("Plus") is shown as two columns of compact tiles, Settings last and across the bottom when
 * it would be alone on its row (Alpha 5); other menus stay lists. The grid keeps whole words in its labels: with a
 * narrow screen or large text it becomes the list of rows.
 */
object VoltMenuGrid {
    const val COLUMNS = 2

    // At 320 dp the captures showed « Téléchar-ger », « Enregi-strer », « Paramètr-es » split mid-word and « Cartes
    // autour de (vous) » cut: a tile leaves ~64 dp of text. From 400 dp (S26 at its default zoom: 412) a tile leaves
    // ~110 dp, enough for the longest single word of the menu.
    private const val TWO_COLUMNS_DP = 400f

    @JvmStatic
    fun isGrid(arguments: Bundle?): Boolean = arguments?.getString("id") == MwmActivity.MAIN_MENU_ID

    /** Columns of the grid for this screen, 1 meaning the list of rows. */
    @JvmStatic
    fun columns(config: Configuration): Int = columns(config.screenWidthDp, config.fontScale)

    /** [widthDp] screen width, [fontScale] the system text size: the width in "text units" decides. */
    @JvmStatic
    fun columns(widthDp: Int, fontScale: Float): Int {
        val textWidth = widthDp / fontScale.coerceAtLeast(1f)
        return if (textWidth >= TWO_COLUMNS_DP) COLUMNS else 1
    }

    /** Columns taken by the item at [position] of [count]: the last one (Settings) fills the rest of its row. */
    @JvmStatic
    fun span(position: Int, count: Int, columns: Int): Int =
        if (position == count - 1) columns - position % columns else 1
}
