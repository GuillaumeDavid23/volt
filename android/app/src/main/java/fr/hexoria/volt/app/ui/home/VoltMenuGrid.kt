package fr.hexoria.volt.app.ui.home

import android.content.res.Configuration
import android.os.Bundle
import app.organicmaps.MwmActivity

/**
 * The main menu of the map ("Plus", UI 2.1) is shown as a grid of tiles; other menus stay lists. The grid keeps whole
 * words in its labels: fewer columns on a narrow screen or with large text, the list of rows when even two would
 * break them.
 */
object VoltMenuGrid {
    const val COLUMNS = 3
    private const val THREE_COLUMNS_DP = 280f
    private const val TWO_COLUMNS_DP = 200f

    @JvmStatic
    fun isGrid(arguments: Bundle?): Boolean = arguments?.getString("id") == MwmActivity.MAIN_MENU_ID

    /** Columns of the grid for this screen, 1 meaning the list of rows. */
    @JvmStatic
    fun columns(config: Configuration): Int = columns(config.screenWidthDp, config.fontScale)

    /** [widthDp] screen width, [fontScale] the system text size: the width in "text units" decides. */
    @JvmStatic
    fun columns(widthDp: Int, fontScale: Float): Int {
        val textWidth = widthDp / fontScale.coerceAtLeast(1f)
        return when {
            textWidth >= THREE_COLUMNS_DP -> COLUMNS
            textWidth >= TWO_COLUMNS_DP -> 2
            else -> 1
        }
    }
}
