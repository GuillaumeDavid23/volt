package fr.hexoria.volt.app.search

import android.content.Context
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import fr.hexoria.volt.ev.search.SearchResultIcon

/**
 * A3 hybrid presentation of a search result row: hexagonal badge for car chargers, pin otherwise. The row never
 * shows a charger availability: the search engine has none, and an unverified one must not look certain.
 */
object VoltSearchResultRow {
    private var chargerTypes: List<String>? = null
    private var chargerTypesLocale: String? = null

    @JvmStatic
    fun bindIcon(icon: ImageView, localizedFeatureType: String?) {
        val ctx = icon.context
        when (SearchResultIcon.of(localizedFeatureType, carChargerTypes(ctx))) {
            SearchResultIcon.CHARGER -> {
                icon.setImageResource(R.drawable.ic_volt_hex_charge)
                ImageViewCompat.setImageTintList(icon, null)
                icon.contentDescription = localizedFeatureType
            }

            SearchResultIcon.PLACE -> {
                icon.setImageResource(R.drawable.ic_volt_pin)
                ImageViewCompat.setImageTintList(icon, ContextCompat.getColorStateList(ctx, R.color.volt_brand))
                icon.contentDescription = null
            }
        }
    }

    /** Localized names of the car charging station types, as the engine names them; cached per language. */
    private fun carChargerTypes(ctx: Context): List<String> {
        val locale = ConfigurationCompat.getLocales(ctx.resources.configuration)[0]?.toLanguageTag()
        chargerTypes?.takeIf { chargerTypesLocale == locale }?.let { return it }
        return listOf(
            ctx.getString(app.organicmaps.sdk.R.string.type_amenity_charging_station),
            ctx.getString(app.organicmaps.sdk.R.string.type_amenity_charging_station_motorcar),
        ).also {
            chargerTypes = it
            chargerTypesLocale = locale
        }
    }
}
