package fr.hexoria.volt.ev.search

import java.util.Locale

/** Leading icon of a search result row: the hexagonal charger badge for car chargers, a pin otherwise. */
enum class SearchResultIcon {
    CHARGER,
    PLACE,
    ;

    companion object {
        /**
         * [featureType] is the localized type of the result as the search engine gives it; [carChargerTypes] the
         * localized names of the car charging station types in the same language. Bicycle stations are not chargers.
         */
        fun of(featureType: String?, carChargerTypes: Collection<String>): SearchResultIcon {
            val type = featureType?.trim()?.lowercase(Locale.ROOT)
            if (type.isNullOrEmpty()) return PLACE
            return if (carChargerTypes.any { it.trim().lowercase(Locale.ROOT) == type }) CHARGER else PLACE
        }
    }
}
