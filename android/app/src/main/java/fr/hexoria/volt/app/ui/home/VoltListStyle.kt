package fr.hexoria.volt.app.ui.home

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import fr.hexoria.volt.ev.places.ListPalette

/**
 * Visual identity of a bookmark list in My places: the color comes from [ListPalette] (shared logic),
 * this class only paints it. It is decoration only; the bookmarks keep their own colors.
 */
object VoltListStyle {
    private const val TILE_ALPHA = 61 // 24 %
    fun colorOf(listId: Long): Int = ListPalette.colorOf(listId).toInt()

    @JvmStatic
    fun bind(row: View, listId: Long) {
        val tile = row.findViewById<View>(R.id.volt_list_tile) ?: return
        val color = colorOf(listId)
        ViewCompat.setBackgroundTintList(tile, ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, TILE_ALPHA)))
        ImageViewCompat.setImageTintList(
            row.findViewById<ImageView>(R.id.volt_list_icon),
            ColorStateList.valueOf(color),
        )
    }
}
