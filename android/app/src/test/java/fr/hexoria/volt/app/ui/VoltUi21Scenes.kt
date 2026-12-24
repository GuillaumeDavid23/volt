package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.organicmaps.R
import fr.hexoria.volt.app.ui.home.HomeShortcut
import fr.hexoria.volt.app.ui.home.VoltHomeBar
import fr.hexoria.volt.app.ui.home.VoltListStyle

/**
 * UI 2.1 scenes: collapsed home sheet, open home sheet and "Plus" grid, over a plain map placeholder
 * (the map needs the engine). Texts are fixed samples, not data read by the app.
 */
object VoltUi21Scenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "30-home-bar" to { a -> homeBar(a) },
        "31-home-sheet" to ::homeSheet,
        "32-plus-grid" to ::plusGrid,
        "33-my-places" to ::myPlaces,
        "34-home-bar-first-launch" to { a -> homeBar(a, firstLaunch = true) },
    )

    private fun overMap(a: AppCompatActivity, content: View, top: Int? = null): Bitmap {
        val root = FrameLayout(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map))
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            if (top == null) {
                params.gravity = Gravity.BOTTOM
            } else {
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                params.topMargin = top
            }
            addView(content, params)
        }
        a.setContentView(root)
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun homeBar(a: AppCompatActivity, firstLaunch: Boolean = false): Bitmap {
        val bottom = LayoutInflater.from(a).inflate(R.layout.map_buttons_bottom, null)
        val chips = bottom.findViewById<ViewGroup>(R.id.volt_home_chips)
        val fixed = chips.findViewById<View>(R.id.btn_bookmarks)
        chips.removeAllViews()
        if (firstLaunch) {
            val offer = HomeShortcut(
                R.drawable.ic_volt_pin,
                a.getString(R.string.volt_nearby_title),
                a.getString(R.string.volt_home_nearby_offer),
                accentSubtitle = true,
            ) {}
            chips.addView(VoltHomeBar.chip(chips, offer))
        }
        chips.addView(
            VoltHomeBar.chip(
                chips,
                HomeShortcut(R.drawable.ic_volt_home, a.getString(R.string.volt_place_home), "8,4 km") {
                },
            ),
        )
        chips.addView(
            VoltHomeBar.chip(
                chips,
                HomeShortcut(
                    R.drawable.ic_volt_work,
                    a.getString(R.string.volt_place_work),
                    a.getString(R.string.volt_home_place_set_address),
                    accentSubtitle = true,
                ) {},
            ),
        )
        val chargers = HomeShortcut(
            R.drawable.ic_volt_charging,
            a.getString(R.string.volt_home_chargers),
            a.getString(R.string.volt_home_chargers_nearby),
            energy = true,
        ) {}
        chips.addView(VoltHomeBar.chip(chips, chargers))
        chips.addView(fixed)
        listOf("Amiens", "Gare d'Abbeville").forEach {
            chips.addView(
                VoltHomeBar.chip(
                    chips,
                    HomeShortcut(R.drawable.ic_volt_clock, it, a.getString(R.string.volt_home_recent)) {
                    },
                ),
            )
        }
        return overMap(a, bottom)
    }

    private fun homeSheet(a: AppCompatActivity): Bitmap {
        val inflater = LayoutInflater.from(a)
        val sheet = inflater.inflate(R.layout.volt_home_sheet, null)
        sheet.setBackgroundResource(R.drawable.bg_volt_sheet)
        val tiles = sheet.findViewById<ViewGroup>(R.id.volt_sheet_tiles)
        listOf(
            Triple(R.drawable.ic_volt_home, R.string.volt_place_home, null),
            Triple(R.drawable.ic_volt_work, R.string.volt_place_work, R.string.volt_home_place_set_address),
            Triple(R.drawable.ic_volt_charging, R.string.volt_home_chargers, R.string.volt_home_chargers_nearby),
            Triple(R.drawable.ic_volt_star, R.string.volt_my_places, null),
        ).forEachIndexed { i, (icon, title, subtitle) ->
            val tile = inflater.inflate(R.layout.volt_home_tile, tiles, false)
            tile.findViewById<ImageView>(R.id.volt_tile_icon).setImageResource(icon)
            tile.findViewById<TextView>(R.id.volt_tile_title).setText(title)
            tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
                if (subtitle != null) setText(subtitle)
                visibility = if (subtitle != null) View.VISIBLE else View.GONE
            }
            if (i > 0) (tile.layoutParams as LinearLayout.LayoutParams).marginStart = 24
            if (title == R.string.volt_place_home) {
                tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
                    text = "8,4 km"
                    visibility = View.VISIBLE
                }
            }
            tiles.addView(tile)
        }
        val recent = sheet.findViewById<ViewGroup>(R.id.volt_sheet_recent)
        listOf("Amiens", "Gare d'Abbeville", "Crécy-en-Ponthieu").forEach {
            val row = inflater.inflate(R.layout.volt_home_row, recent, false)
            row.findViewById<TextView>(R.id.volt_row_title).text = it
            recent.addView(row)
        }
        val places = sheet.findViewById<ViewGroup>(R.id.volt_sheet_places)
        listOf("Favoris" to 14, "Arrêts recharge" to 8, "Restaurants" to 5).forEach { (name, count) ->
            val card = inflater.inflate(R.layout.volt_home_list_card, places, false)
            card.findViewById<TextView>(R.id.volt_list_title).text = name
            card.findViewById<TextView>(R.id.volt_list_subtitle).text =
                a.resources.getQuantityString(R.plurals.volt_home_places_count, count, count)
            places.addView(card)
        }
        sheet.findViewById<View>(R.id.volt_sheet_places_empty).visibility = View.GONE
        val top = (a.resources.displayMetrics.heightPixels * (1 - HALF_RATIO)).toInt()
        return overMap(a, sheet, top)
    }

    private fun plusGrid(a: AppCompatActivity): Bitmap {
        val inflater = LayoutInflater.from(a)
        val sheet = inflater.inflate(R.layout.bottom_sheet, null) as ViewGroup
        sheet.findViewById<View>(R.id.bottomSheetTitle).visibility = View.GONE
        val list = sheet.findViewById<View>(R.id.bottomSheetMenuContainer)
        val index = sheet.indexOfChild(list)
        sheet.removeView(list)
        val padding = a.resources.getDimensionPixelSize(R.dimen.volt_space_m)
        val grid = GridLayout(a).apply {
            columnCount = 3
            setPadding(padding, 0, padding, padding)
        }
        PLUS.forEach { (title, icon) ->
            val tile = inflater.inflate(R.layout.volt_menu_grid_item, grid, false)
            tile.findViewById<TextView>(R.id.bottom_sheet_menu_item_text).setText(title)
            tile.findViewById<ImageView>(R.id.bottom_sheet_menu_item_icon).setImageResource(icon)
            if (icon == R.drawable.ic_download) {
                tile.findViewById<TextView>(R.id.bottom_sheet_menu_item_badge).apply {
                    text = "2"
                    visibility = View.VISIBLE
                }
            }
            grid.addView(
                tile,
                GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                    GridLayout.spec(GridLayout.UNDEFINED, 1f),
                ).apply { width = 0 },
            )
        }
        sheet.addView(grid, index)
        sheet.setBackgroundResource(R.drawable.bg_volt_sheet)
        return overMap(a, sheet)
    }

    private fun myPlaces(a: AppCompatActivity): Bitmap {
        val inflater = LayoutInflater.from(a)
        val screen = inflater.inflate(R.layout.fragment_bookmark_categories, null) as ViewGroup
        val header = screen.findViewById<ViewGroup>(R.id.volt_places_header)
        listOf(
            Triple(R.drawable.ic_volt_home, R.string.volt_place_home, "8,4 km"),
            Triple(
                R.drawable.ic_volt_work,
                R.string.volt_place_work,
                a.getString(R.string.volt_home_place_set_address),
            ),
            Triple(R.drawable.ic_volt_clock, R.string.volt_places_history, null),
        ).forEachIndexed { i, (icon, title, subtitle) ->
            val tile = inflater.inflate(R.layout.volt_home_tile, header, false)
            tile.setBackgroundResource(R.drawable.bg_volt_places_tile)
            tile.findViewById<ImageView>(R.id.volt_tile_icon).setImageResource(icon)
            tile.findViewById<TextView>(R.id.volt_tile_title).setText(title)
            tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
                text = subtitle
                visibility = if (subtitle != null) View.VISIBLE else View.GONE
                if (title == R.string.volt_place_work) setTextColor(ContextCompat.getColor(a, R.color.volt_brand))
            }
            if (i > 0) {
                (tile.layoutParams as ViewGroup.MarginLayoutParams).marginStart =
                    a.resources.getDimensionPixelSize(R.dimen.volt_space_s)
            }
            header.addView(tile)
        }
        val recycler = screen.findViewById<View>(R.id.recycler)
        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(recycler.paddingLeft, recycler.paddingTop, recycler.paddingRight, 0)
        }
        listOf("Favoris" to 14, "Arrêts recharge" to 8, "Restaurants" to 5, "Vacances 2026" to 23)
            .forEachIndexed { i, (name, count) ->
                val row = inflater.inflate(R.layout.item_bookmark_category, list, false)
                row.findViewById<TextView>(R.id.name).text = name
                row.findViewById<TextView>(R.id.size).text =
                    a.resources.getQuantityString(R.plurals.volt_home_places_count, count, count)
                row.findViewById<View>(R.id.eye).isSelected = true
                VoltListStyle.bind(row, i.toLong())
                list.addView(row)
            }
        val index = screen.indexOfChild(recycler)
        screen.removeView(recycler)
        screen.addView(list, index, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        a.setContentView(screen)
        return VoltScreenshots.capture(a.window.decorView)
    }

    private const val HALF_RATIO = 0.55f

    private val PLUS = listOf(
        R.string.download_maps to R.drawable.ic_download,
        R.string.volt_nearby_title to R.drawable.ic_volt_pin,
        R.string.volt_home_avoid_areas to R.drawable.ic_volt_route,
        R.string.volt_home_vehicle to R.drawable.ic_volt_car,
        R.string.start_track_recording to R.drawable.ic_track_recording_off,
        R.string.share_my_location to R.drawable.ic_share,
        R.string.placepage_add_place_button to R.drawable.ic_plus,
        R.string.settings to R.drawable.ic_settings,
    )
}
