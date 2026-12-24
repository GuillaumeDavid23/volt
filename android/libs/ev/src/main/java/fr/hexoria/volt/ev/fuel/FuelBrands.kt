package fr.hexoria.volt.ev.fuel

import java.io.BufferedReader

/** How sure the brand of a station is (docs/volt/places/FUEL_DATA.md §3.6). A preference applies at MEDIUM or HIGH. */
enum class BrandConfidence {
    /** A known shop next to the station only: 87-92 % right nationally. */
    LOW,

    /** The OpenStreetMap tags of the station alone: 93 % right. */
    MEDIUM,

    /** The OpenStreetMap brand tag and the shops next to it agree: 97 % right, still not a certainty. */
    HIGH,
}

/** Where a brand comes from, for the attribution shown with it. */
enum class BrandSource {
    /** Tags of the station in OpenStreetMap (ODbL, separate file). */
    OSM_TAGS,

    /** Known shops next to the station (places-brands pack, SIRENE and Overture). */
    NEIGHBOUR_SHOP,
}

/** A station's brand; [supermarket] null when the brand table does not say. */
data class StationBrand(
    val brand: String,
    val confidence: BrandConfidence,
    val source: BrandSource,
    val supermarket: Boolean?,
)

/**
 * The OpenStreetMap brands of a country's stations (file fuel-brands-osm-<CC>), joined to the prices by station id.
 * ODbL: kept apart from the Licence Ouverte prices, with its own [attribution].
 */
class FuelBrands(
    val country: String,
    val sourceDate: String,
    val attribution: String,
    val byId: Map<String, StationBrand>,
) {
    companion object {
        const val KIND = "fuel-brands"
        const val SCHEMA = 1
        private const val COLUMNS = 6

        /** Throws [IllegalArgumentException] for another kind or schema; skips a line it cannot read. */
        fun parse(reader: BufferedReader): FuelBrands {
            val head = reader.readLine()?.removePrefix("# ")?.split('\t')?.associate {
                it.substringBefore('=') to it.substringAfter('=', "")
            }.orEmpty()
            require(head["kind"] == KIND) { "Not a fuel brands file" }
            require(head["schema"]?.toIntOrNull() == SCHEMA) { "Unsupported fuel brands schema ${head["schema"]}" }
            var attribution = ""
            val byId = HashMap<String, StationBrand>()
            reader.forEachLine { line ->
                when {
                    line.startsWith("# attribution=") -> attribution = line.removePrefix("# attribution=")

                    line.startsWith("#") || line.isBlank() -> Unit

                    else -> {
                        val f = line.split('\t')
                        val conf = f.getOrNull(3)?.let { c -> BrandConfidence.entries.firstOrNull { it.name == c } }
                        if (f.size >= COLUMNS && f[1].isNotEmpty() && conf != null) {
                            byId[f[0]] = StationBrand(f[1], conf, BrandSource.OSM_TAGS, supermarket(f[5]))
                        }
                    }
                }
            }
            return FuelBrands(head["country"].orEmpty(), head["source_date"].orEmpty(), attribution, byId)
        }

        internal fun supermarket(field: String?): Boolean? = when (field) {
            "1" -> true
            "0" -> false
            else -> null
        }
    }
}
