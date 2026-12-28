package fr.hexoria.volt.app.search

import android.content.Context
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import app.organicmaps.sdk.R as SdkR
import fr.hexoria.volt.ev.search.SearchResultIcon
import java.util.Locale

/**
 * A3 hybrid presentation of a search result row: hexagonal badge for car chargers; for the other places, a category
 * glyph (food, shop, hotel, fuel, parking) on a tinted tile, the pin when the type is none of them. The row never
 * shows a charger availability: the search engine has none, and an unverified one must not look certain.
 */
object VoltSearchResultRow {
    /** Families of the result rows, matched on the localized type the engine gives (same strings as the core's). */
    enum class Category(@DrawableRes val icon: Int, vararg val types: Int) {
        FOOD(
            R.drawable.ic_volt_food,
            SdkR.string.type_amenity_restaurant,
            SdkR.string.type_amenity_cafe,
            SdkR.string.type_amenity_fast_food,
            SdkR.string.type_amenity_food_court,
            SdkR.string.type_amenity_ice_cream,
            SdkR.string.type_amenity_bar,
            SdkR.string.type_amenity_pub,
        ),
        SHOP(
            R.drawable.ic_volt_a451_shop,
            SdkR.string.type_shop_supermarket,
            SdkR.string.type_shop_convenience,
            SdkR.string.type_shop_mall,
            SdkR.string.type_shop_department_store,
            SdkR.string.type_shop_bakery,
            SdkR.string.type_shop_greengrocer,
        ),
        HOTEL(
            R.drawable.ic_volt_a451_hotel,
            SdkR.string.type_tourism_hotel,
            SdkR.string.type_tourism_motel,
            SdkR.string.type_tourism_hostel,
            SdkR.string.type_tourism_guest_house,
            SdkR.string.type_tourism_apartment,
            SdkR.string.type_tourism_chalet,
        ),
        FUEL(R.drawable.ic_volt_a451_fuel, SdkR.string.type_amenity_fuel),
        PARKING(
            R.drawable.ic_volt_parking,
            SdkR.string.type_amenity_parking,
            SdkR.string.type_amenity_parking_multi_storey,
            SdkR.string.type_amenity_parking_underground,
        ),
        PLACE(R.drawable.ic_volt_pin),
    }

    private var chargerTypes: List<String>? = null
    private var categories: Map<String, Category>? = null
    private var cachedLocale: String? = null

    @JvmStatic
    fun bindIcon(icon: ImageView, localizedFeatureType: String?) {
        val ctx = icon.context
        if (isCharger(ctx, localizedFeatureType)) {
            icon.setImageResource(R.drawable.ic_volt_hex_charge)
            icon.background = null
            ImageViewCompat.setImageTintList(icon, null)
            icon.contentDescription = localizedFeatureType
            return
        }
        // The type is already written in the row's category line: the glyph is decoration.
        icon.setImageResource(categoryOf(ctx, localizedFeatureType).icon)
        icon.setBackgroundResource(R.drawable.bg_volt_icon_tile)
        ImageViewCompat.setImageTintList(icon, ContextCompat.getColorStateList(ctx, R.color.volt_cyan))
        icon.contentDescription = null
    }

    fun isCharger(ctx: Context, localizedFeatureType: String?): Boolean =
        SearchResultIcon.of(localizedFeatureType, carChargerTypes(ctx)) == SearchResultIcon.CHARGER

    /** Family of a localized type; [Category.PLACE] for anything else (towns, streets, unknown types). */
    @JvmStatic
    fun categoryOf(ctx: Context, localizedFeatureType: String?): Category {
        val type = localizedFeatureType?.let(::normalize)
        if (type.isNullOrEmpty()) return Category.PLACE
        return categories(ctx)[type] ?: Category.PLACE
    }

    private fun normalize(s: String) = s.trim().lowercase(Locale.ROOT)

    private fun refresh(ctx: Context) {
        val locale = ConfigurationCompat.getLocales(ctx.resources.configuration)[0]?.toLanguageTag()
        if (locale == cachedLocale && chargerTypes != null) return
        cachedLocale = locale
        chargerTypes =
            listOf(SdkR.string.type_amenity_charging_station, SdkR.string.type_amenity_charging_station_motorcar)
                .map(ctx::getString)
        val map = HashMap<String, Category>()
        // First family wins when two types share a translation.
        Category.entries.forEach { c -> c.types.forEach { map.putIfAbsent(normalize(ctx.getString(it)), c) } }
        categories = map
    }

    /** Localized names of the car charging station types, as the engine names them; cached per language. */
    private fun carChargerTypes(ctx: Context): List<String> {
        refresh(ctx)
        return chargerTypes.orEmpty()
    }

    private fun categories(ctx: Context): Map<String, Category> {
        refresh(ctx)
        return categories.orEmpty()
    }
}
