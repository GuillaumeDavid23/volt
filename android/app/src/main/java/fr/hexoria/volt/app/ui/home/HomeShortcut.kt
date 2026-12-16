package fr.hexoria.volt.app.ui.home

import androidx.annotation.DrawableRes

/** One entry of the home sheet, shown as a chip (collapsed bar) or a tile (open sheet). */
internal data class HomeShortcut(
    @DrawableRes val icon: Int,
    val title: String,
    val subtitle: String?,
    val energy: Boolean = false,
    /** The subtitle is an action ("Set"), shown in the accent color. */
    val accentSubtitle: Boolean = false,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
) {
    val description: String get() = listOfNotNull(title, subtitle).joinToString(", ")
}
