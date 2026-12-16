package fr.hexoria.volt.ev

/**
 * What the place page says about the charging stations at a place, built from static open data only.
 *
 * The card describes ONE station, the nearest: its power, connectors, price and payment are never mixed with
 * those of a neighbouring station. Other stations within the radius are only listed, each with its own data.
 * Real-time availability is not part of the summary: the open data has none, so the page always says it is unknown.
 */
data class ChargerSummary(
    /** The station the card describes: the nearest one. */
    val station: ChargingStation,
    /** Distance from the place to [station], in meters. */
    val distanceMeters: Double,
    /** Other stations within the radius, nearest first, never merged into [station]. */
    val others: List<Nearby>,
) {
    data class Nearby(val station: ChargingStation, val distanceMeters: Double)

    /** Highest power of the station's charge points (the open data does not give it per connector). */
    val maxPowerKw: Double get() = station.maxPowerKw
    val connectors: Set<Connector> get() = station.connectors
    val pointCount: Int? get() = station.pointCount
    val network: String? get() = station.network?.trim()?.takeIf(String::isNotEmpty)
    val cardPayment: Boolean? get() = station.cardPayment
    val pricing: String? get() = station.pricing?.trim()?.takeIf(String::isNotEmpty)
    val source: String get() = station.source

    val powerClass: PowerClass get() = PowerClass.of(maxPowerKw)

    /** True when the stations are at the place itself, not merely nearby. */
    val isAtPlace: Boolean get() = distanceMeters <= AT_PLACE_METERS

    /**
     * Whether the vehicle can plug in: null when the open data lists no connector at all,
     * so an unknown is never shown as compatible or incompatible.
     */
    fun compatibleWith(vehicleConnectors: Set<Connector>): Boolean? =
        if (connectors.isEmpty()) null else connectors.any { it in vehicleConnectors }

    /**
     * The vehicle's own maximum on each connector the station offers and the vehicle accepts (DC curve peak for
     * CCS/CHAdeMO, on-board charger for Type 2). It is a property of the car, not of the station: the power the
     * car really gets also depends on the charge point, which the open data does not detail per connector.
     */
    fun vehicleLimitsKw(vehicle: VehicleProfile): Map<Connector, Double> =
        connectors.filter { it in vehicle.connectors }.associateWith {
            when (it) {
                Connector.TYPE2 -> vehicle.maxAcKw
                Connector.CCS, Connector.CHADEMO -> vehicle.dcCurve.peakKw
            }
        }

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
                .sortedWith(compareBy({ it.second }, { it.first.id }))
            if (withDistance.isEmpty()) return null
            val (nearest, distance) = withDistance.first()
            return ChargerSummary(
                station = nearest,
                distanceMeters = distance,
                others = withDistance.drop(1).map { Nearby(it.first, it.second) },
            )
        }
    }
}
