package fr.hexoria.volt.app.ui.home

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R

/**
 * Visual identity of a bookmark list in My places: a color picked from the list id, so a list keeps
 * the same color across screens. It is decoration only; the bookmarks keep their own colors.
 */
object VoltListStyle {
    private const val TILE_ALPHA = 61 // 24 %
    private val COLORS = intArrayOf(
        0xFF0EA5E9.toInt(),
        0xFF22C55E.toInt(),
        0xFFF59E0B.toInt(),
        0xFFEF4444.toInt(),
        0xFFA855F7.toInt(),
        0xFF14B8A6.toInt(),
    )

    fun colorOf(listId: Long): Int = COLORS[Math.floorMod(listId, COLORS.size.toLong()).toInt()]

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
