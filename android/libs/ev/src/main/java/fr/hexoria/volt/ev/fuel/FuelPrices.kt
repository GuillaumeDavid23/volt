package fr.hexoria.volt.ev.fuel

import fr.hexoria.volt.ev.garage.FuelType
import java.io.BufferedReader
import kotlin.math.cos
import kotlin.math.floor

/**
 * Fuel codes of the common file (docs/volt/places/FUEL_DATA.md), from the EN 16942 labels at the pump, so that the
 * prices of other European countries use the same codes.
 */
enum class FuelCode {
    B7,
    E5_95,
    E5_98,
    E10,
    E85,
    LPG,
    ;

    companion object {
        fun of(code: String): FuelCode? = entries.firstOrNull { it.name == code }

        /** The code the garage's fuel is sold under. Which other fuels a car accepts is the vehicle's rule. */
        fun of(type: FuelType): FuelCode = when (type) {
            FuelType.SP95 -> E5_95
            FuelType.SP95_E10 -> E10
            FuelType.SP98 -> E5_98
            FuelType.DIESEL -> B7
            FuelType.E85 -> E85
            FuelType.LPG -> LPG
        }
    }
}

/** A price as the station declared it, with the time it did (UTC epoch seconds). */
data class FuelPrice(val perLitre: Double, val updatedEpochS: Long)

/** How old a price is. A missing price has no age: it is null, never 0 and never an average. */
enum class PriceAge {
    /** At most 2 days old. */
    FRESH,

    /** 2 to 7 days. */
    RECENT,

    /** 7 to 30 days: shown with its date, never presented as a saving. */
    OLD,

    /** More than 30 days: treated as an unknown price. */
    TOO_OLD,
    ;

    companion object {
        private const val DAY_S = 86_400L
        private const val FRESH_DAYS = 2
        private const val RECENT_DAYS = 7
        private const val OLD_DAYS = 30

        fun of(price: FuelPrice, nowEpochS: Long): PriceAge {
            val age = nowEpochS - price.updatedEpochS
            return when {
                age <= FRESH_DAYS * DAY_S -> FRESH
                age <= RECENT_DAYS * DAY_S -> RECENT
                age <= OLD_DAYS * DAY_S -> OLD
                else -> TOO_OLD
            }
        }
    }
}

/** A rupture the station declared; [sinceEpochS] null when it gave no date. Never a live stock level. */
data class FuelRupture(val temporary: Boolean, val sinceEpochS: Long?)

data class FuelStation(
    /** Country prefix and the official id ("fr:89100001"); the places packs link the same id (ref ns 'fuel'). */
    val id: String,
    val lat: Double,
    val lon: Double,
    /** Grid step of the published position: 100 m for most French stations, too coarse to tell motorway sides. */
    val positionM: Int,
    val motorway: Boolean,
    val payAtPump24h: Boolean,
    val prices: Map<FuelCode, FuelPrice>,
    val ruptures: Map<FuelCode, FuelRupture>,
    /** OpenStreetMap opening_hours subset, null when unknown. */
    val openingHours: String?,
    val services: Set<String>,
    val postcode: String,
    val city: String,
    /**
     * Brand ("TotalEnergies", "E.Leclerc") with its confidence and source, null when unknown: the official flows
     * have none (FUEL_DATA.md §3.6). Never a certainty; a preference applies only at MEDIUM or HIGH.
     */
    val stationBrand: StationBrand? = null,
) {
    val brand: String? get() = stationBrand?.brand
    val brandConfidence: BrandConfidence? get() = stationBrand?.confidence
    val brandSource: BrandSource? get() = stationBrand?.source

    /** A supermarket station; null when unknown, never assumed false. */
    val supermarket: Boolean? get() = stationBrand?.supermarket

    @Deprecated("Use brand with brandConfidence", ReplaceWith("brand"))
    val probableBrand: String? get() = brand

    /** The official id without its country prefix, as the places packs store it. */
    val officialId: String get() = id.substringAfter(':')

    /** Sold: a price or a temporary rupture. A permanent rupture means the fuel is no longer sold there. */
    fun sells(code: FuelCode): Boolean = code in prices || ruptures[code]?.temporary == true

    fun isOutOf(code: FuelCode): Boolean = code in ruptures
}

/** The header of a country's file. */
data class FuelPricesInfo(
    val country: String,
    val currency: String,
    val version: String,
    /** When the server downloaded the official source (UTC epoch seconds): the "updated" time to show. */
    val fetchedEpochS: Long,
    /** Newest price of the file: older than the download when the source stalls. */
    val latestPriceEpochS: Long,
    val attribution: String,
) {
    /** How long ago the server downloaded the source, to say how old an offline copy is. */
    fun fileAge(nowEpochS: Long): FileAge {
        val age = nowEpochS - fetchedEpochS
        return when {
            age <= CURRENT_S -> FileAge.CURRENT
            age <= DAY_S -> FileAge.TODAY
            age <= WEEK_S -> FileAge.THIS_WEEK
            else -> FileAge.OLDER
        }
    }

    private companion object {
        const val CURRENT_S = 3 * 3600L
        const val DAY_S = 86_400L
        const val WEEK_S = 7 * DAY_S
    }
}

/**
 * Age of the whole file, apart from the age of each price ([PriceAge]): an offline copy says "prix actualisés il y
 * a 2 jours" even when the stations declared their prices earlier.
 */
enum class FileAge {
    /** Downloaded at most 3 hours ago (the server refreshes hourly). */
    CURRENT,

    /** At most 24 hours. */
    TODAY,

    /** At most 7 days. */
    THIS_WEEK,

    /** More than 7 days: every price is at least that old, whatever it says. */
    OLDER,
}

/** One country's fuel prices, read from the common file. Pure Kotlin: shared with the iPhone app. */
class FuelPrices(val info: FuelPricesInfo, val stations: List<FuelStation>) {
    val country: String get() = info.country
    val fetchedEpochS: Long get() = info.fetchedEpochS
    val latestPriceEpochS: Long get() = info.latestPriceEpochS
    val attribution: String get() = info.attribution

    private val grid: Map<Long, List<FuelStation>> = stations.groupBy { cell(it.lat, it.lon) }

    /**
     * The same prices with the OpenStreetMap brands of [osm] where they are at least as sure as the brand of the
     * prices file. The attribution then names both sources.
     */
    fun withBrands(osm: FuelBrands): FuelPrices {
        if (osm.country != country || osm.byId.isEmpty()) return this
        val merged = stations.map { s ->
            val b = osm.byId[s.id]
            val current = s.stationBrand
            if (b != null && (current == null || b.confidence >= current.confidence)) s.copy(stationBrand = b) else s
        }
        return FuelPrices(info.copy(attribution = info.attribution + " ; enseignes : " + osm.attribution), merged)
    }

    /** Stations within [radiusKm] of a point that sell one of [fuels] (all when empty), nearest first. */
    fun stationsNear(
        lat: Double,
        lon: Double,
        radiusKm: Double,
        fuels: Set<FuelCode> = emptySet(),
    ): List<FuelStation> {
        val dLat = radiusKm / KM_PER_DEG
        val dLon = radiusKm / (KM_PER_DEG * cos(Math.toRadians(lat)).coerceAtLeast(MIN_COS))
        val out = ArrayList<Pair<Double, FuelStation>>()
        var y = floor((lat - dLat) / CELL_DEG).toLong()
        while (y * CELL_DEG <= lat + dLat) {
            var x = floor((lon - dLon) / CELL_DEG).toLong()
            while (x * CELL_DEG <= lon + dLon) {
                for (s in grid[key(y, x)].orEmpty()) {
                    if (fuels.isNotEmpty() && fuels.none { s.sells(it) }) continue
                    val d = distanceKm(lat, lon, s.lat, s.lon)
                    if (d <= radiusKm) out += d to s
                }
                x++
            }
            y++
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    /**
     * What a litre of [code] costs around a point, to estimate a trip: the median of the nearest prices of the week.
     * Never the price of one station, and null when too few are known.
     */
    fun typicalNear(lat: Double, lon: Double, code: FuelCode, nowEpochS: Long): Double? {
        val around = stationsNear(lat, lon, TYPICAL_KM, setOf(code)).mapNotNull { it.prices[code] }
            .filter { PriceAge.of(it, nowEpochS) <= PriceAge.RECENT }
            .take(TYPICAL_MOST).map { it.perLitre }.sorted()
        return if (around.size < TYPICAL_LEAST) null else around[around.size / 2]
    }

    companion object {
        const val KIND = "fuel-prices"
        const val SCHEMA = 2
        private const val TYPICAL_KM = 25.0
        private const val TYPICAL_LEAST = 3
        private const val TYPICAL_MOST = 15
        private const val CELL_DEG = 0.1
        private const val KM_PER_DEG = 111.32
        private const val MIN_COS = 0.01
        private const val KEY_SHIFT = 32
        private const val COLUMNS = 11
        private const val BRAND = 11
        private const val BRAND_CONF = 12
        private const val SUPERMARKET = 13

        private fun key(y: Long, x: Long) = (y shl KEY_SHIFT) xor (x and 0xffffffffL)

        private fun cell(lat: Double, lon: Double) = key(floor(lat / CELL_DEG).toLong(), floor(lon / CELL_DEG).toLong())

        private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val x = (lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
            val y = lat2 - lat1
            return kotlin.math.sqrt(x * x + y * y) * KM_PER_DEG
        }

        /**
         * Reads the decompressed file. Throws [IllegalArgumentException] for another kind, schema or a missing
         * header; skips a line it cannot read rather than guess its values.
         */
        fun parse(reader: BufferedReader): FuelPrices {
            val head = reader.readLine()?.removePrefix("# ")?.split('\t')?.associate {
                it.substringBefore('=') to it.substringAfter('=', "")
            }.orEmpty()
            require(head["kind"] == KIND) { "Not a fuel prices file" }
            require(head["schema"]?.toIntOrNull() == SCHEMA) { "Unsupported fuel prices schema ${head["schema"]}" }
            var attribution = ""
            val stations = ArrayList<FuelStation>()
            reader.forEachLine { line ->
                when {
                    line.startsWith("# attribution=") -> attribution = line.removePrefix("# attribution=")
                    line.startsWith("#") || line.isBlank() -> Unit
                    else -> station(line)?.let { stations += it }
                }
            }
            val info = FuelPricesInfo(
                country = head["country"].orEmpty(),
                currency = head["currency"].orEmpty(),
                version = head["version"].orEmpty(),
                fetchedEpochS = head["fetched"]?.toLongOrNull() ?: 0,
                latestPriceEpochS = head["latest_price"]?.toLongOrNull() ?: 0,
                attribution = attribution,
            )
            return FuelPrices(info, stations)
        }

        /** "B7:1.899:1798448897;E10:…": a price of 0, unreadable or of an unknown fuel is left out. */
        private fun prices(field: String): Map<FuelCode, FuelPrice> = field.split(';').mapNotNull { p ->
            val f = p.split(':').takeIf { it.size == 3 }
            val code = f?.let { FuelCode.of(it[0]) }
            val value = f?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 }
            val at = f?.get(2)?.toLongOrNull()
            if (code != null && value != null && at != null) code to FuelPrice(value, at) else null
        }.toMap()

        /** "E5_95:P:1669451422;E85:T:": permanent or temporary, with its date when given. */
        private fun ruptures(field: String): Map<FuelCode, FuelRupture> = field.split(';').mapNotNull { r ->
            val f = r.split(':').takeIf { it.size == 3 }
            val code = f?.let { FuelCode.of(it[0]) }
            if (f != null && code != null) code to FuelRupture(f[1] == "T", f[2].toLongOrNull()) else null
        }.toMap()

        private fun station(line: String): FuelStation? {
            val f = line.split('\t')
            if (f.size < COLUMNS) return null
            return FuelStation(
                id = f[0],
                lat = f[1].toDoubleOrNull() ?: return null,
                lon = f[2].toDoubleOrNull() ?: return null,
                positionM = f[3].toIntOrNull() ?: 0,
                motorway = 'A' in f[4],
                payAtPump24h = "24" in f[4],
                prices = prices(f[5]),
                ruptures = ruptures(f[6]),
                openingHours = f[7].ifEmpty { null },
                services = f[8].split(',').filter { it.isNotEmpty() }.toSet(),
                postcode = f[9],
                city = f[10],
                stationBrand = brand(f),
            )
        }

        /** Columns 12-14; a brand without a confidence (files before 22/12 21:00) is LOW. */
        private fun brand(f: List<String>): StationBrand? {
            val name = f.getOrNull(BRAND)?.ifEmpty { null } ?: return null
            val conf = f.getOrNull(BRAND_CONF)?.let { c -> BrandConfidence.entries.firstOrNull { it.name == c } }
            return StationBrand(
                name,
                conf ?: BrandConfidence.LOW,
                BrandSource.NEIGHBOUR_SHOP,
                FuelBrands.supermarket(f.getOrNull(SUPERMARKET)),
            )
        }
    }
}
