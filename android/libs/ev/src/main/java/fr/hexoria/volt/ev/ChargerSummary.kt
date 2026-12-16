package fr.hexoria.volt.ev

/**
 * What the place page says about the charging stations at a place, built from static open data only.
 *
 * Several records of the same site (one per operator entry or per pool) are merged. Real-time availability
 * is not part of the summary: the open data has none, so the page always says it is unknown.
 */
data class ChargerSummary(
    /** Stations within the search radius, nearest first. */
    val stations: List<ChargingStation>,
    /** Distance from the place to the nearest station, in meters. */
    val nearestMeters: Double,
    val maxPowerKw: Double,
    val connectors: Set<Connector>,
    /** Sum of charge points, or null when a station does not say how many it has. */
    val pointCount: Int?,
    val networks: List<String>,
    /** True if one station accepts a card, false if all say no, null when unknown. */
    val cardPayment: Boolean?,
    val pricing: String?,
    val source: String,
) {
    val powerClass: PowerClass get() = PowerClass.of(maxPowerKw)

    /** True when the stations are at the place itself, not merely nearby. */
    val isAtPlace: Boolean get() = nearestMeters <= AT_PLACE_METERS

    /**
     * Whether the vehicle can plug in: null when the open data lists no connector at all,
     * so an unknown is never shown as compatible or incompatible.
     */
    fun compatibleWith(vehicleConnectors: Set<Connector>): Boolean? =
        if (connectors.isEmpty()) null else connectors.any { it in vehicleConnectors }

    enum class PowerClass {
        /** AC or small DC, up to 22 kW. */
        NORMAL,

        /** DC between 22 and 150 kW. */
        FAST,

        /** DC from 150 kW. */
        ULTRA_FAST,

        UNKNOWN,
        ;

        companion object {
            fun of(kw: Double): PowerClass = when {
                !kw.isFinite() || kw <= 0.0 -> UNKNOWN
                kw >= ULTRA_FAST_KW -> ULTRA_FAST
                kw > NORMAL_MAX_KW -> FAST
                else -> NORMAL
            }
        }
    }

    companion object {
        /** A charging station point and its OSM object are rarely more than a few dozen meters apart. */
        const val DEFAULT_RADIUS_METERS = 60.0

        const val AT_PLACE_METERS = 25.0
        private const val NORMAL_MAX_KW = 22.0
        private const val ULTRA_FAST_KW = 150.0
        private const val METERS_PER_KM = 1000.0

        /** Summary of the stations around ([lat], [lon]), or null if there is none within [radiusMeters]. */
        @JvmStatic
        fun near(
            provider: ChargingStationProvider,
            lat: Double,
            lon: Double,
            radiusMeters: Double = DEFAULT_RADIUS_METERS,
        ): ChargerSummary? {
            if (!lat.isFinite() || !lon.isFinite()) return null
            val withDistance = provider.stationsNear(lat, lon, radiusMeters / METERS_PER_KM)
                .map { it to Geo.distanceKm(lat, lon, it.lat, it.lon) * METERS_PER_KM }
                .filter { it.second <= radiusMeters }
                .sortedBy { it.second }
            if (withDistance.isEmpty()) return null
            val stations = withDistance.map { it.first }
            return ChargerSummary(
                stations = stations,
                nearestMeters = withDistance.first().second,
                maxPowerKw = stations.maxOf { it.maxPowerKw },
                connectors = stations.flatMapTo(sortedSetOf()) { it.connectors },
                pointCount = stations.map { it.pointCount }.let { counts ->
                    if (counts.any { it == null }) null else counts.sumOf { it ?: 0 }
                },
                networks = stations.mapNotNull { it.network?.trim()?.takeIf(String::isNotEmpty) }.distinct(),
                cardPayment = cardPayment(stations),
                pricing = stations.firstNotNullOfOrNull { it.pricing?.trim()?.takeIf(String::isNotEmpty) },
                source = stations.first().source,
            )
        }

        private fun cardPayment(stations: List<ChargingStation>): Boolean? {
            val answers = stations.mapNotNull { it.cardPayment }
            return when {
                answers.any { it } -> true
                answers.size == stations.size -> false
                else -> null
            }
        }
    }
}
