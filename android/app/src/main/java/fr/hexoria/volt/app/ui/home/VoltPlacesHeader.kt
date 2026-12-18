package fr.hexoria.volt.app.ui.home

import android.app.Activity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.ev.places.ShortcutKind

/** Home, Work and History tiles at the top of My places (UI 2.1). */
object VoltPlacesHeader {
    @JvmStatic
    fun bind(header: ViewGroup?, activity: Activity) {
        if (header == null) return
        header.removeAllViews()
        val shortcuts = ShortcutKind.entries.map { kind ->
            VoltPlaceShortcuts.shortcut(activity, kind) { bind(header, activity) }
        } + HomeShortcut(R.drawable.ic_volt_clock, activity.getString(R.string.volt_places_history), null) {
            activity.startActivity(
                VoltPlaceShortcuts.mapIntent(activity).putExtra(VoltPlaceShortcuts.EXTRA_OPEN_SEARCH, true),
            )
        }
        val inflater = LayoutInflater.from(activity)
        shortcuts.forEachIndexed { i, shortcut ->
            val tile = inflater.inflate(R.layout.volt_home_tile, header, false)
            tile.findViewById<ImageView>(R.id.volt_tile_icon).setImageResource(shortcut.icon)
            tile.findViewById<TextView>(R.id.volt_tile_title).text = shortcut.title
            tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
                text = shortcut.subtitle
                isVisible = !shortcut.subtitle.isNullOrEmpty()
                if (shortcut.accentSubtitle) setTextColor(ContextCompat.getColor(context, R.color.volt_brand))
            }
            tile.contentDescription = shortcut.description
            tile.setBackgroundResource(R.drawable.bg_volt_places_tile)
            tile.setOnClickListener { shortcut.onClick() }
            shortcut.onLongClick?.let { longClick ->
                tile.setOnLongClickListener {
                    longClick()
                    true
                }
            }
            if (i > 0) {
                (tile.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
                    activity.resources.getDimensionPixelSize(R.dimen.volt_space_s)
            }
            header.addView(tile)
        }
    }
}
