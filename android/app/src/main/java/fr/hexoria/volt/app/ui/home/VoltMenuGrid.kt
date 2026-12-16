package fr.hexoria.volt.app.ui.home

import android.os.Bundle
import app.organicmaps.MwmActivity

/** The main menu of the map ("Plus", UI 2.1) is shown as a grid of tiles; other menus stay lists. */
object VoltMenuGrid {
    const val COLUMNS = 3

    @JvmStatic
    fun isGrid(arguments: Bundle?): Boolean = arguments?.getString("id") == MwmActivity.MAIN_MENU_ID
}
