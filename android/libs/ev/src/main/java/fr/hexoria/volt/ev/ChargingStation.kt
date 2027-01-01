package fr.hexoria.volt.ev

/** Real-time state of a station. UNKNOWN is the default and must never be shown as "available". */
enum class Availability { UNKNOWN, AVAILABLE, OCCUPIED, OUT_OF_SERVICE }

/**
 * A charging station as Volt sees it, whatever the provider (IRVE, OSM, Open Charge Map...).
 * Static fields come from open data; [availability] comes from a real-time feed if any.
 */
data class ChargingStation(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val maxPowerKw: Double,
    val connectors: Set<Connector>,
    val pointCount: Int? = null,
    val network: String? = null,
    val pricing: String? = null,
    val cardPayment: Boolean? = null,
    val source: String,
    val availability: Availability = Availability.UNKNOWN,
    val availabilityTimestampMs: Long? = null,
    /** Town of the station when the source gives it (IRVE `consolidated_commune`), for names that are codes. */
    val town: String? = null,
    /** Declared opening hours, as the source writes them ([fr.hexoria.volt.ev.charge.ChargerHours]). */
    val hours: String? = null,
    /** How many of [pointCount] give [FAST_KW] or more; null when the source does not say. Never how many are free. */
    val fastPointCount: Int? = null,
    /** What its open data says against it ([ChargerDoubt]); empty for a confirmed charger. */
    val doubts: Set<ChargerDoubt> = emptySet(),
) {
    /** Shown « à confirmer », and taken only after the confirmed ones. */
    val toConfirm: Boolean get() = doubts.isNotEmpty()

    /**
     * Power this station can give [profile], 0 without a common connector. Some sites declare 150 kW and only a Type 2
     * socket: that power belongs to a plug nobody declared, so the car's own charger is all that may be counted on.
     */
    fun powerForKw(profile: VehicleProfile): Double {
        val common = connectors intersect profile.connectors
        return when {
            common.isEmpty() -> 0.0
            common.any { it != Connector.TYPE2 } -> maxPowerKw
            else -> minOf(maxPowerKw, profile.maxAcKw)
        }
    }

    /** [fastPointCount] when it says more than [pointCount]: a fast station that also has slower points. */
    val fastAmongPoints: Int? get() = fastPointCount?.takeIf { pointCount != null && it in 1 until pointCount }

    companion object {
        const val FAST_KW = 50.0
    }
}

/**
 * What the router said of a station's real road access ([StationAccess]). Only [VERIFIED] is a checked access; any
 * other state keeps the straight-line estimate, and the driver sees « Accès routier à confirmer » for a station by a
 * fast road. It says nothing of who may charge there: the pack only holds stations declared open to all.
 */
enum class AccessCheck {
    /** Not by a fast road: not asked, the straight-line estimate holds. */
    NOT_ASKED,

    /** Driven by the router from the route to the station and back. */
    VERIFIED,

    /** Asked, but its turn did not come within the time given to the batch. */
    TIMEOUT,

    /** The router found no way between the route and the station. */
    UNREACHABLE,

    /** Further from the route than the router checks. */
    TOO_FAR,

    /** Asked, and no answer came back at all. */
    NOT_CALCULATED,
}

/** A station projected on a route: where along it, and how far off it. */
data class StationOnRoute(
    val station: ChargingStation,
    val routeKm: Double,
    /** Extra distance to reach the station and come back to the route (round trip). */
    val detourKm: Double,
    /**
     * Close to a fast road on the side of the oncoming traffic: probably a service area of the other carriageway,
     * whose real detour [detourKm] does not show ([RouteCorridor.stationsAlong]). The planner avoids it when it can.
     */
    val farSide: Boolean = false,
    /** Within [RouteCorridor.ACCESS_CHECK_M] of a fast road, either side: worth asking the router its real access. */
    val nearFastRoad: Boolean = false,
    /** Extra driving time measured by the router from the route and back ([StationAccess]); null = estimated. */
    val measuredDetourS: Double? = null,
    /** The router's answer on its access ([StationAccess]). */
    val access: AccessCheck = AccessCheck.NOT_ASKED,
) {
    /** By a fast road and its access not checked by the router: the driver is told it is to confirm. */
    val accessToConfirm: Boolean get() = nearFastRoad && access != AccessCheck.VERIFIED

    /** Extra driving time of the stop: measured when known, else [detourKm] at [speedKmh]. */
    fun detourS(speedKmh: Double): Double = measuredDetourS ?: (detourKm / speedKmh * S_PER_HOUR)

    private companion object {
        const val S_PER_HOUR = 3600.0
    }
}

/** Any source of stations. Implementations: IRVE file, OSM map data, test fixtures. */
fun interface ChargingStationProvider {
    fun stationsNear(lat: Double, lon: Double, radiusKm: Double): List<ChargingStation>
}

/** Merges several providers; the first provider wins on duplicate ids. */
class CompositeStationProvider(private val providers: List<ChargingStationProvider>) : ChargingStationProvider {
    override fun stationsNear(lat: Double, lon: Double, radiusKm: Double): List<ChargingStation> =
        providers.flatMap { it.stationsNear(lat, lon, radiusKm) }.distinctBy { it.id }
}
