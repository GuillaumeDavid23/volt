package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.voice.natural.MiniJson

/**
 * A trip the driver saved from its preparation, to prepare it again another day: where it goes and how, never a line
 * on the map nor a level or an arrival, which are worked out again each time.
 */
data class SavedTrip(
    val id: String,
    val name: String,
    /** Null: from wherever the car is when the trip is opened. */
    val start: SavedStop?,
    val destination: SavedStop,
    /** The driver's own stops and VoltNav's charging stops, in route order. */
    val stops: List<SavedStop>,
    val vehicleId: String?,
    /** What the route avoids, as the app names it. */
    val avoids: List<String> = emptyList(),
    val pinnedIds: List<String> = emptyList(),
    val excludedIds: List<String> = emptyList(),
    /** Length of the route when it was saved, for the list; null when unknown. */
    val km: Double? = null,
    /** Last saved or opened: the list shows the latest first. */
    val usedMs: Long,
    /** The departure chosen when it was saved; null for « now ». */
    val departureMs: Long? = null,
) {
    /** The chosen departure while it is still ahead: once it went by, the trip leaves now. */
    fun departureAt(nowMs: Long): Long? = departureMs?.takeIf { it > nowMs }

    val chargeStops: Int get() = stops.count { it.chargeId != null }

    val driverStops: List<SavedStop> get() = stops.filter { it.chargeId == null }

    /** Same places in the same order, whatever the chargers, the vehicle and the options. */
    fun sameRouteAs(other: SavedTrip): Boolean = places() == other.places()

    private fun places() = (listOf(start) + driverStops + destination).map {
        it?.let { p -> TripKey.place(p.lat, p.lon) }
    }

    /** What the preparation checks once the route is there, as for a trip taken up again. */
    fun snapshot(nowMs: Long) = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = destination,
        stops = stops,
        vehicleId = vehicleId,
        routing = "car",
        lastLat = null,
        lastLon = null,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = null,
        remainingS = null,
        lastActivityMs = nowMs,
        pinnedIds = pinnedIds,
        excludedIds = excludedIds,
        guiding = false,
    )
}

/** The driver's saved trips, latest first. Neutral JSON, readable by a future iOS app. */
data class SavedTrips(val trips: List<SavedTrip> = emptyList()) {
    /** Adds [trip], or replaces the one with its id. */
    fun put(trip: SavedTrip) =
        SavedTrips((trips.filterNot { it.id == trip.id } + trip).sortedByDescending { it.usedMs })

    fun remove(id: String) = SavedTrips(trips.filterNot { it.id == id })

    fun trip(id: String): SavedTrip? = trips.firstOrNull { it.id == id }

    fun sameRouteAs(trip: SavedTrip): SavedTrip? = trips.firstOrNull { it.sameRouteAs(trip) }

    fun toJson(): String = "{\"version\":$VERSION,\"trips\":[" + trips.joinToString(",") { json(it) } + "]}"

    companion object {
        const val VERSION = 1

        /** An unreadable trip is left out, the others stay. */
        @JvmStatic
        fun parse(json: String?): SavedTrips {
            val file = json?.let { runCatching { MiniJson.parse(it) }.getOrNull() } as? Map<*, *> ?: return SavedTrips()
            return SavedTrips((file["trips"] as? List<*>).orEmpty().mapNotNull(::trip))
        }

        private fun trip(v: Any?): SavedTrip? {
            val m = v as? Map<*, *> ?: return null
            return SavedTrip(
                id = m["id"] as? String ?: return null,
                name = m["name"] as? String ?: "",
                start = TripSnapshot.stop(m["start"]),
                destination = TripSnapshot.stop(m["destination"]) ?: return null,
                stops = (m["stops"] as? List<*>).orEmpty().mapNotNull(TripSnapshot::stop),
                vehicleId = m["vehicleId"] as? String,
                avoids = strings(m["avoids"]),
                pinnedIds = strings(m["pinned"]),
                excludedIds = strings(m["excluded"]),
                km = (m["km"] as? Number)?.toDouble(),
                usedMs = (m["used"] as? Number)?.toLong() ?: 0,
                departureMs = (m["departure"] as? Number)?.toLong(),
            )
        }

        private fun strings(v: Any?) = (v as? List<*>).orEmpty().filterIsInstance<String>()

        private fun json(t: SavedTrip) = buildString {
            append("{\"id\":").append(TripSnapshot.quote(t.id))
            append(",\"name\":").append(TripSnapshot.quote(t.name))
            t.start?.let { append(",\"start\":").append(TripSnapshot.stopJson(it)) }
            append(",\"destination\":").append(TripSnapshot.stopJson(t.destination))
            append(",\"stops\":[").append(t.stops.joinToString(",") { TripSnapshot.stopJson(it) }).append(']')
            t.vehicleId?.let { append(",\"vehicleId\":").append(TripSnapshot.quote(it)) }
            append(",\"avoids\":").append(list(t.avoids))
            append(",\"pinned\":").append(list(t.pinnedIds))
            append(",\"excluded\":").append(list(t.excludedIds))
            t.km?.let { append(",\"km\":").append(TripSnapshot.num(it)) }
            t.departureMs?.let { append(",\"departure\":").append(it) }
            append(",\"used\":").append(t.usedMs).append('}')
        }

        private fun list(values: List<String>) = values.joinToString(",", "[", "]") { TripSnapshot.quote(it) }
    }
}
