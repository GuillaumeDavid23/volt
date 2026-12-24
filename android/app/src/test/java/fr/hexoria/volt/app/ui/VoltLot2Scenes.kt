package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.organicmaps.R
import app.organicmaps.sdk.R as SdkR
import app.organicmaps.utils.Graphics
import fr.hexoria.volt.app.search.VoltSearchResultRow

/**
 * Lot 2 scenes: search, place page charging card, route planning, navigation panel, offline maps and
 * empty states. Layouts and ids are looked up by name so the same file also renders the "before"
 * captures on the previous commit, where the VoltNav layouts do not exist yet (they are then skipped).
 * Texts are fixed samples: the screens need the map engine to fill themselves.
 */
object VoltLot2Scenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "20-search" to ::search,
        "20b-search-history" to ::searchHistory,
        "21-place-charger" to ::placeCharger,
        "22-route-plan" to ::routePlan,
        "23-nav-panel" to ::navPanel,
        "24-offline-maps" to ::offlineMaps,
        "25-empty-state" to ::emptyState,
        "26-favorites" to ::favorites,
    )

    private fun drawable(a: AppCompatActivity, name: String): Int =
        a.resources.getIdentifier(name, "drawable", a.packageName)

    private fun favorites(a: AppCompatActivity): Bitmap {
        val col = column(a).apply { setPadding(0, 0, 0, 0) }
        fun card(v: View, position: String) = v.apply {
            setBackgroundResource(drawable(a, "bg_card_item_$position"))
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let {
                it.marginStart = 40
                it.marginEnd = 40
            }
        }
        inflate(a, "item_bookmark_group_list_header", col)?.let { col.addView(it.text("text_message", "Lists")) }
        listOf("Trips" to "12 bookmarks", "Charging stops" to "8 bookmarks", "Restaurants" to "5 bookmarks")
            .forEachIndexed { i, (name, size) ->
                inflate(a, "item_bookmark_category", col)?.let {
                    it.findViewById<View?>(id(a, "eye"))?.isSelected = i != 2
                    col.addView(card(it.text("name", name).text("size", size), listOf("top", "middle", "bottom")[i]))
                }
            }
        inflate(a, "item_bookmark_section_title", col)?.let { col.addView(it.text("text", "Bookmarks")) }
        val icons = listOf(
            "ic_bookmark_charging_station" to 0xFF0E9F6E.toInt(),
            "ic_bookmark_transport" to 0xFF2F6FED.toInt(),
        )
        listOf("Ionity Aire de Nemours" to "12 km · Charging stops", "Home" to "3.3 km · Trips").forEachIndexed {
                i,
                b,
            ->
            inflate(a, "item_bookmark", col)?.let {
                // The adapter draws the coloured bookmark icon at bind time; the scene does the same.
                it.findViewById<ImageView?>(id(a, "iv__bookmark_color"))?.setImageDrawable(
                    Graphics.drawCircleAndImage(
                        icons[i].second,
                        R.dimen.track_circle_size,
                        drawable(a, icons[i].first),
                        R.dimen.bookmark_icon_size,
                        a,
                    ),
                )
                col.addView(
                    card(
                        it.text("tv__bookmark_name", b.first).text("tv__bookmark_distance", b.second),
                        listOf("top", "bottom")[i],
                    ),
                )
            }
        }
        inflate(a, "item_bookmark_button", col)?.let {
            it.findViewById<ImageView?>(id(a, "image"))?.setImageResource(drawable(a, "ic_import"))
            col.addView(card(it.text("text", "Import bookmarks and tracks"), "single"))
        }
        return page(a, col)
    }

    private fun id(a: AppCompatActivity, name: String): Int = a.resources.getIdentifier(name, "id", a.packageName)

    private fun layout(a: AppCompatActivity, name: String): Int =
        a.resources.getIdentifier(name, "layout", a.packageName)

    private fun inflate(a: AppCompatActivity, name: String, parent: ViewGroup): View? =
        layout(a, name).takeIf { it != 0 }?.let { LayoutInflater.from(a).inflate(it, parent, false) }

    private fun View.text(idName: String, value: CharSequence): View {
        val id = resources.getIdentifier(idName, "id", context.packageName)
        if (id != 0) {
            findViewById<TextView?>(id)?.apply {
                text = value
                visibility = View.VISIBLE
            }
        }
        return this
    }

    private fun View.show(idName: String): View {
        val id = resources.getIdentifier(idName, "id", context.packageName)
        if (id != 0) findViewById<View?>(id)?.visibility = View.VISIBLE
        return this
    }

    private fun column(a: AppCompatActivity, background: Int = R.color.bg_window): LinearLayout =
        LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(a, background))
        }

    private fun page(a: AppCompatActivity, content: View): Bitmap {
        val scroll = ScrollView(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.bg_window))
            addView(content)
        }
        return VoltScreenshots.screen(a, scroll.also { it.isFillViewport = true }, keepBackground = true)
    }

    /**
     * The search sheet as SearchFragment lays it out: handle, the sheet's search field (here with « Nemours » typed),
     * then the results. Category and opening state are the app's own French strings (core type names,
     * editor_time_open); the icon is bound by VoltSearchResultRow as SearchAdapter does. Names, addresses and
     * distances are samples.
     */
    private fun search(a: AppCompatActivity): Bitmap {
        val col = searchSheet(a, "Nemours")
        listOf(
            Triple("Ionity Aire de Nemours", a.getString(SdkR.string.type_amenity_charging_station_motorcar), "Ionity"),
            Triple("Carrefour Nemours", a.getString(SdkR.string.type_shop_supermarket), null),
            Triple("Hôtel de l’Écu", a.getString(SdkR.string.type_tourism_hotel), "★★★"),
        ).zip(
            listOf(
                "A6, Nemours, France" to "12 km",
                "Avenue Carnot, Nemours" to "13 km",
                "Place Jean Jaurès, Nemours" to "14 km",
            ),
        ).forEach { (what, where) ->
            val (title, kind, detail) = what
            inflate(a, "item_search_result", col)?.let { v ->
                // Same description as the core's: localized type, then « • » and the details (brand, stars).
                val description = listOfNotNull(kind, detail).joinToString(" • ")
                v.text("title", title).text("description", description).text("region", where.first)
                    .text("distance", where.second).text("open", a.getString(R.string.editor_time_open))
                v.findViewById<TextView?>(id(a, "open"))?.setTextColor(ContextCompat.getColor(a, R.color.volt_success))
                v.findViewById<ImageView?>(id(a, "volt_result_icon"))?.let { icon ->
                    VoltSearchResultRow.bindIcon(icon, kind)
                }
                col.addView(v)
            }
        }
        return page(a, col)
    }

    /** History tab of the search sheet: recent queries and « Clear search history », query still empty. */
    fun searchHistory(a: AppCompatActivity): Bitmap {
        val col = searchSheet(a, null)
        // The sheet's own tabs (fragment_search), titled as TabAdapter titles them.
        val tabs = LayoutInflater.from(a).inflate(R.layout.fragment_search, null)
            .findViewById<ViewGroup>(R.id.tab_frame)
        (tabs.parent as ViewGroup).removeView(tabs)
        tabs.findViewById<com.google.android.material.tabs.TabLayout>(R.id.tabs).apply {
            addTab(newTab().setText(R.string.history))
            addTab(newTab().setText(R.string.categories))
        }
        col.addView(tabs)
        listOf("Superchargeur Tesla Nemours", "Ionity Aire de Nemours").forEach {
            inflate(a, "item_search_recent", col)?.let { v -> col.addView((v as TextView).apply { text = it }) }
        }
        inflate(a, "item_search_clear_history", col)?.let(col::addView)
        return page(a, col)
    }

    /** Sheet background, handle and the search field of SearchFragment (toolbar_with_search_no_elevation). */
    private fun searchSheet(a: AppCompatActivity, query: String?): LinearLayout {
        val col = column(a, R.color.bg_cards)
        inflate(a, "bottom_sheet_handle", col)?.let(col::addView)
        inflate(a, "toolbar_with_search_no_elevation", col)?.let {
            col.addView(it)
            // As SearchFragment's toolbar: no back arrow in the sheet, the search glyph instead.
            it.findViewById<View?>(R.id.back)?.visibility = View.GONE
            it.findViewById<View?>(R.id.progress)?.visibility = View.GONE
            query?.let { q -> it.findViewById<TextView>(R.id.query).text = q }
        }
        return col
    }

    private fun placeCharger(a: AppCompatActivity): Bitmap {
        val col = column(a)
        val card = inflate(a, "volt_place_charger", col)
        if (card != null) {
            col.addView(card)
            // By name: the sample only exists from lot 2 on.
            Class.forName("fr.hexoria.volt.app.ui.VoltChargerSample").getMethod("render", View::class.java)
                .invoke(null, card)
        }
        return page(a, col)
    }

    private fun routePlan(a: AppCompatActivity): Bitmap {
        val col = column(a, R.color.bg_cards)
        inflate(a, "altitude_chart_panel", col)?.let {
            col.addView(
                it.text("time_vehicle", "1 h 05 min • 82 km")
                    .text("volt_route_ev_battery", "38 % at arrival (estimate)")
                    .text("volt_route_ev_stops", "1 charging stop on the way")
                    .show("volt_route_ev"),
            )
        }
        // Same parent as in the app: a horizontal row where the button takes the remaining weight.
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        inflate(a, "routing_start_button", row)?.let(row::addView)
        col.addView(row)
        return page(a, col)
    }

    private fun navPanel(a: AppCompatActivity): Bitmap {
        val col = column(a, R.color.bg_cards)
        inflate(a, "layout_nav_bottom", col)?.let {
            col.addView(
                it.text("time_estimate", "22:57").text("time_hour_value", "1").text("time_hour_dimen", "h")
                    .text("time_minute_value", "05").text("time_minute_dimen", "min")
                    .text("distance_value", "82").text("distance_dimen", "km")
                    .text("volt_nav_battery_text", "38 % at arrival (estimate)").show("volt_nav_battery"),
            )
        }
        return page(a, col)
    }

    private fun offlineMaps(a: AppCompatActivity): Bitmap {
        val col = column(a, R.color.bg_cards)
        inflate(a, "downloader_item_header", col)?.let { col.addView(it.text("title", "Downloaded")) }
        listOf("Île-de-France" to "312 MB", "Centre-Val de Loire" to "198 MB", "Bourgogne" to "240 MB").forEach {
            inflate(a, "downloader_item", col)?.let { v ->
                col.addView(v.text("name", it.first).text("subtitle", "France").text("size", it.second))
            }
        }
        inflate(a, "fragment_downloader", col)?.let { fragment ->
            val action = fragment.findViewById<View>(R.id.action)
            (action.parent as ViewGroup).removeView(action)
            (action as TextView).text = a.getString(R.string.downloader_update_all_button)
            action.visibility = View.VISIBLE
            col.addView(action)
        }
        return page(a, col)
    }

    private fun emptyState(a: AppCompatActivity): Bitmap {
        val placeholder = app.organicmaps.widget.PlaceholderView(a)
        placeholder.gravity = android.view.Gravity.CENTER
        // Normally called by the XML inflater.
        app.organicmaps.widget.PlaceholderView::class.java.getDeclaredMethod("onFinishInflate")
            .apply { isAccessible = true }.invoke(placeholder)
        placeholder.setContent(R.string.search_not_found, R.string.search_not_found_query)
        val col = column(a, R.color.bg_cards).apply { gravity = android.view.Gravity.CENTER }
        col.addView(placeholder)
        return page(a, col)
    }
}
