package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.Geo
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.util.Locale

/** A stop of a saved trip. [chargeId] is the charger id for a stop VoltNav added, null for the driver's own. */
data class SavedStop(
    val lat: Double,
    val lon: Double,
    val title: String,
    val chargeId: String? = null,
    val passed: Boolean = false,
    /** What the place is, as the search named it (« Bus stop »); null when unknown or in older files. */
    val detail: String? = null,
)

/**
 * Which of the routes proposed the trip is on, apart from its geometry (`routing::volt::RoutePick`): the route built
 * again from further on is then of the same kind, instead of the fastest one the driver had not taken.
 */
data class RoutePick(
    val tollFree: Boolean = false,
    val shorter: Boolean = false,
    /** Where the trip started (latitude, longitude), for the second toll-free route: found by what the first takes. */
    val secondFrom: Pair<Double, Double>? = null,
    /** A place only that second route goes by, for when no road is left where the trip started. */
    val secondBy: Pair<Double, Double>? = null,
) {
    /** As `Framework.nativeSetResumedRoutePick` takes it. */
    val values: DoubleArray
        get() {
            val bits = (if (tollFree) TOLL_FREE else 0) or (if (shorter) SHORTER else 0)
            val places = listOfNotNull(secondFrom, secondBy.takeIf { secondFrom != null })
            return doubleArrayOf(bits.toDouble()) + places.flatMap { listOf(it.first, it.second) }
        }

    companion object {
        private const val TOLL_FREE = 1
        private const val SHORTER = 2

        /** What `Framework.nativeGetRoutePick` gave; null when there is no route now. */
        @JvmStatic
        fun of(values: DoubleArray?): RoutePick? {
            val bits = values?.firstOrNull()?.toInt() ?: return null
            val from = if (values.size > 2) values[1] to values[2] else null
            val by = if (values.size > 4) values[3] to values[4] else null
            return RoutePick(bits and TOLL_FREE != 0, bits and SHORTER != 0, from, by)
        }
    }
}

/**
 * The trip being driven, saved after each meaningful change so it survives the app being closed, killed or the
 * phone restarting. Neutral JSON, readable by a future iOS app.
 */
data class TripSnapshot(
    val status: Status,
    val destination: SavedStop,
    val stops: List<SavedStop>,
    val vehicleId: String?,
    /** Road type, avoid options and routing profile, as the app spells them. */
    val routing: String,
    val lastLat: Double?,
    val lastLon: Double?,
    val socPercent: Double?,
    val socOrigin: DataOrigin?,
    val socTimeMs: Long?,
    /** Distance and time left at the last save, for the resume card; null when unknown. */
    val remainingKm: Double?,
    val remainingS: Double?,
    val lastActivityMs: Long,
    /** True while a charging session was open. */
    val charging: Boolean = false,
    /** Chargers the driver chose in place of one of the plan's (« Remplacer »): kept by a later plan. */
    val pinnedIds: List<String> = emptyList(),
    /** Chargers the driver took off or replaced: never proposed again for this trip. */
    val excludedIds: List<String> = emptyList(),
    /**
     * True when the guidance was running at the last save (periodic saves while guiding). False once the driver
     * stopped it, even as a pause near a charger, and once the trip is planned again. Never a permission to start.
     */
    val guiding: Boolean = status == Status.DRIVING && !charging,
    /**
     * Identity of the trip across process deaths and resumes ([TripIds]): a charging session belongs to the trip it
     * was started on ([ChargeSessions]). Null in files written before version 4.
     */
    val tripId: String? = null,
    /** Null when unknown: saved by an older version, or no route yet. */
    val routePick: RoutePick? = null,
) {
    enum class Status { DRIVING, CHARGING, FINISHED, CANCELLED }

    val chargeStopsLeft: Int get() = stops.count { it.chargeId != null && !it.passed }

    /** Stops still ahead, in order: what a resumed trip goes through. */
    val stopsLeft: List<SavedStop> get() = stops.filterNot { it.passed }

    fun toJson(): String = buildString {
        append("{\"version\":").append(VERSION)
        append(",\"status\":\"").append(status.name).append('"')
        append(",\"destination\":").append(stopJson(destination))
        append(",\"stops\":[").append(stops.joinToString(",") { stopJson(it) }).append(']')
        vehicleId?.let { append(",\"vehicleId\":").append(quote(it)) }
        append(",\"routing\":").append(quote(routing))
        lastLat?.let { append(",\"lastLat\":").append(num(it)) }
        lastLon?.let { append(",\"lastLon\":").append(num(it)) }
        socPercent?.let { append(",\"soc\":").append(num(it)) }
        socOrigin?.let { append(",\"socOrigin\":\"").append(it.name).append('"') }
        socTimeMs?.let { append(",\"socTime\":").append(it) }
        remainingKm?.let { append(",\"remainingKm\":").append(num(it)) }
        remainingS?.let { append(",\"remainingS\":").append(num(it)) }
        append(",\"lastActivity\":").append(lastActivityMs)
        append(",\"charging\":").append(charging)
        append(",\"pinned\":[").append(pinnedIds.joinToString(",") { quote(it) }).append(']')
        append(",\"excluded\":[").append(excludedIds.joinToString(",") { quote(it) }).append(']')
        append(",\"guiding\":").append(guiding)
        tripId?.let { append(",\"tripId\":").append(quote(it)) }
        routePick?.let {
            append(",\"route\":{\"tollFree\":").append(it.tollFree)
            append(",\"shorter\":").append(it.shorter)
            it.secondFrom?.let { (lat, lon) ->
                append(",\"fromLat\":").append(num(lat)).append(",\"fromLon\":").append(num(lon))
            }
            it.secondBy?.let { (lat, lon) ->
                append(",\"byLat\":").append(num(lat)).append(",\"byLon\":").append(num(lon))
            }
            append('}')
        }
        append('}')
    }

    companion object {
        const val VERSION = 4

        /** Null for anything unreadable: a broken file never blocks the start of the app. */
        @JvmStatic
        fun parse(json: String): TripSnapshot? = runCatching {
            @Suppress("UNCHECKED_CAST")
            val m = MiniJson.parse(json) as Map<String, Any?>
            val status = Status.valueOf(m["status"] as String)
            val charging = m["charging"] == true
            TripSnapshot(
                status = status,
                destination = stop(m["destination"])!!,
                stops = (m["stops"] as? List<*>).orEmpty().mapNotNull { stop(it) },
                vehicleId = m["vehicleId"] as? String,
                routing = m["routing"] as? String ?: "",
                lastLat = d(m["lastLat"]),
                lastLon = d(m["lastLon"]),
                socPercent = d(m["soc"]),
                socOrigin = (m["socOrigin"] as? String)?.let { o -> DataOrigin.entries.firstOrNull { it.name == o } },
                socTimeMs = d(m["socTime"])?.toLong(),
                remainingKm = d(m["remainingKm"]),
                remainingS = d(m["remainingS"]),
                lastActivityMs = d(m["lastActivity"])!!.toLong(),
                charging = charging,
                // Absent before version 2: nothing pinned nor excluded.
                pinnedIds = (m["pinned"] as? List<*>).orEmpty().filterIsInstance<String>(),
                excludedIds = (m["excluded"] as? List<*>).orEmpty().filterIsInstance<String>(),
                // Absent before version 3: a trip saved as driving was being guided.
                guiding = m["guiding"] as? Boolean ?: (status == Status.DRIVING && !charging),
                // Absent before version 4: the next save gives the trip an id.
                tripId = m["tripId"] as? String,
                routePick = (m["route"] as? Map<*, *>)?.let { r ->
                    fun place(name: String) = d(r["${name}Lat"])?.let { lat -> d(r["${name}Lon"])?.let { lat to it } }
                    RoutePick(r["tollFree"] == true, r["shorter"] == true, place("from"), place("by"))
                },
            )
        }.getOrNull()

        internal fun stop(v: Any?): SavedStop? {
            val m = v as? Map<*, *> ?: return null
            return SavedStop(
                d(m["lat"]) ?: return null,
                d(m["lon"]) ?: return null,
                m["title"] as? String ?: "",
                m["chargeId"] as? String,
                m["passed"] == true,
                m["detail"] as? String,
            )
        }

        internal fun stopJson(s: SavedStop) = buildString {
            append("{\"lat\":").append(num(s.lat)).append(",\"lon\":").append(num(s.lon))
            append(",\"title\":").append(quote(s.title))
            s.chargeId?.let { append(",\"chargeId\":").append(quote(it)) }
            s.detail?.let { append(",\"detail\":").append(quote(it)) }
            append(",\"passed\":").append(s.passed).append('}')
        }

        private fun d(v: Any?): Double? = (v as? Number)?.toDouble()

        internal fun num(v: Double) = String.format(Locale.ROOT, "%.6f", v).trimEnd('0').trimEnd('.')

        internal fun quote(s: String) = buildString {
            append('"')
            for (c in s) {
                when {
                    c == '"' -> append("\\\"")
                    c == '\\' -> append("\\\\")
                    c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
                    else -> append(c)
                }
            }
            append('"')
        }
    }
}

/**
 * The charging stops of a resumed trip, as a plan to CHECK on the route rebuilt from the current position, not a new
 * plan (candidate 2: « Resume my trip » planned everything again, 10 h 57 instead of 10 h 17, and lost the charger
 * the driver had chosen with « Remplacer »). Only a check that fails makes the app plan again, keeping the driver's
 * choices ([TripSnapshot.pinnedIds], [TripSnapshot.excludedIds]).
 */
object ResumedStops {
    /**
     * VoltNav's stops still ahead in [snapshot], found by charger id among [along] (the chargers of the rebuilt
     * route), in route order. Null when one is no longer on the route or in the data: the trip is then planned again.
     * Levels and charge times are placeholders, the route check computes them.
     */
    @JvmStatic
    fun plan(snapshot: TripSnapshot, along: List<StationOnRoute>, driveTimeS: Double): ChargePlan? {
        val ids = snapshot.stopsLeft.mapNotNull { it.chargeId }
        if (ids.isEmpty()) return null
        val byId = along.associateBy { it.station.id }
        val stops = ids.map { id -> byId[id] ?: return null }
            .sortedBy { it.routeKm }
            .map { ChargeStop(it, 0.0, 0.0, 0.0) }
        return ChargePlan(true, stops, 0.0, driveTimeS, 0.0)
    }
}

/** What to do with a saved trip when VoltNav starts. */
sealed interface ResumeDecision {
    /** Guidance is still running (the app was only in the background): show it, no question. */
    data object ShowRunning : ResumeDecision

    /** Offer « Reprendre votre trajet vers … ? ». */
    data class Offer(val snapshot: TripSnapshot) : ResumeDecision

    /** Forget it, for [reason]. */
    data class Drop(val reason: Reason) : ResumeDecision

    enum class Reason { NONE, FINISHED, CANCELLED, EXPIRED, ARRIVED, MOVED_AWAY }
}

/**
 * Decides whether an interrupted trip is still worth offering. A finished or cancelled trip never comes back; an
 * interrupted one is offered for [MAX_AGE_MS] (longer while charging, which can take a night at home or a hotel),
 * unless the driver is now at the destination or so far from where the trip stopped that it no longer makes sense.
 */
object ResumePolicy {
    const val MAX_AGE_MS = 24L * 3_600_000
    const val MAX_AGE_CHARGING_MS = 36L * 3_600_000
    const val ARRIVED_KM = 0.5

    /** Longer ago, the driver may have stopped somewhere: they look at the trip before it starts. */
    const val JUST_GUIDED_MS = 30L * 60_000

    /** Farther than this from the last position and not on the way: probably another trip. */
    const val MOVED_AWAY_KM = 150.0

    @JvmStatic
    fun decide(
        snapshot: TripSnapshot?,
        nowMs: Long,
        navigationRunning: Boolean,
        hereLat: Double?,
        hereLon: Double?,
    ): ResumeDecision {
        if (snapshot == null) return ResumeDecision.Drop(ResumeDecision.Reason.NONE)
        if (navigationRunning) return ResumeDecision.ShowRunning
        val s = snapshot
        return when {
            s.status == TripSnapshot.Status.FINISHED -> ResumeDecision.Drop(ResumeDecision.Reason.FINISHED)

            s.status == TripSnapshot.Status.CANCELLED -> ResumeDecision.Drop(ResumeDecision.Reason.CANCELLED)

            nowMs - s.lastActivityMs > maxAge(s) || nowMs < s.lastActivityMs ->
                ResumeDecision.Drop(ResumeDecision.Reason.EXPIRED)

            hereLat != null && hereLon != null && arrived(s, hereLat, hereLon) ->
                ResumeDecision.Drop(ResumeDecision.Reason.ARRIVED)

            hereLat != null && hereLon != null && movedAway(s, hereLat, hereLon) ->
                ResumeDecision.Drop(ResumeDecision.Reason.MOVED_AWAY)

            else -> ResumeDecision.Offer(s)
        }
    }

    /** The last position was within [km] of one of VoltNav's charging stops: stopping there is a pause. */
    @JvmStatic
    fun stoppedAtCharger(s: TripSnapshot, km: Double): Boolean {
        val lat = s.lastLat ?: return false
        val lon = s.lastLon ?: return false
        return s.stops.any { it.chargeId != null && Geo.distanceKm(lat, lon, it.lat, it.lon) <= km }
    }

    /** The guidance was running when VoltNav closed, a moment ago: the driver is still on the way. */
    @JvmStatic
    fun wasJustGuided(s: TripSnapshot, nowMs: Long): Boolean =
        s.guiding && !s.charging && nowMs - s.lastActivityMs in 0..JUST_GUIDED_MS

    private fun maxAge(s: TripSnapshot) = if (s.charging) MAX_AGE_CHARGING_MS else MAX_AGE_MS

    private fun arrived(s: TripSnapshot, lat: Double, lon: Double) =
        Geo.distanceKm(lat, lon, s.destination.lat, s.destination.lon) <= ARRIVED_KM

    /** Far from the last position AND not closer to the destination than it was: not the same journey. */
    private fun movedAway(s: TripSnapshot, lat: Double, lon: Double): Boolean {
        val lastLat = s.lastLat ?: return false
        val lastLon = s.lastLon ?: return false
        if (Geo.distanceKm(lat, lon, lastLat, lastLon) <= MOVED_AWAY_KM) return false
        val before = Geo.distanceKm(lastLat, lastLon, s.destination.lat, s.destination.lon)
        val now = Geo.distanceKm(lat, lon, s.destination.lat, s.destination.lon)
        return now >= before
    }
}

/**
 * What VoltNav does at start with what the previous run left: its own [TripSnapshot] and Organic Maps' saved route
 * points. Pure, so every case of a process death (system kill in the background, crash, phone restart) is tested on
 * the JVM. Whatever the case, the guidance is never started here: at most a card is offered, or the route is shown in
 * planning as Organic Maps does.
 */
sealed interface StartupAction {
    /** Nothing saved: nothing to show. */
    data object Nothing : StartupAction

    /** The process survived (only the screen was rebuilt) and guidance is running: show it, ask nothing. */
    data object ShowRunning : StartupAction

    /**
     * Organic Maps' own restore of the saved route, in planning, never guided. [kept] is the trip whose route was kept
     * with « Arrêter et conserver » (its charging stops stay VoltNav's), null for a route planned without a trip.
     */
    data class RestorePlanning(val kept: TripSnapshot?) : StartupAction

    /** Offer « Reprendre votre trajet vers … ? ». */
    data class Offer(val snapshot: TripSnapshot) : StartupAction

    /** Forget the trip and Organic Maps' saved route with it. */
    data class Forget(val reason: ResumeDecision.Reason) : StartupAction
}

object ResumeStartup {
    /**
     * The trip snapshot is the source of truth: an interrupted trip is offered even when Organic Maps' route points
     * are gone (campaign 4, N2: a resume consumed them and nothing wrote them again), its route then being rebuilt
     * from the snapshot. A kept route (« Arrêter et conserver ») comes back in planning, from Organic Maps' points or,
     * when they are gone, from the snapshot: closing the planning ends the kept trip and deletes its snapshot, so a
     * kept snapshot is always a live trip.
     */
    @JvmStatic
    fun decide(
        snapshot: TripSnapshot?,
        hasSavedRoute: Boolean,
        nowMs: Long,
        navigationRunning: Boolean,
        /** Last known position (lat, lon), null when unknown. */
        here: Pair<Double, Double>?,
    ): StartupAction {
        val anything = hasSavedRoute || snapshot != null
        if (navigationRunning) return if (anything) StartupAction.ShowRunning else StartupAction.Nothing
        if (snapshot == null) return if (hasSavedRoute) StartupAction.RestorePlanning(null) else StartupAction.Nothing
        return when (val d = ResumePolicy.decide(snapshot, nowMs, false, here?.first, here?.second)) {
            is ResumeDecision.Offer -> StartupAction.Offer(d.snapshot)

            // The driver stopped the guidance and kept the route: shown in planning as Organic Maps would, never
            // guided.
            is ResumeDecision.Drop -> if (d.reason == ResumeDecision.Reason.CANCELLED) {
                StartupAction.RestorePlanning(snapshot)
            } else {
                StartupAction.Forget(d.reason)
            }

            ResumeDecision.ShowRunning -> StartupAction.ShowRunning
        }
    }
}

/**
 * Organic Maps' saved route points when the activity saves its state. Upstream deletes them in planning until the
 * route is built, so that a restart never brings back an earlier route of that planning. A route kept with « Arrêter
 * et conserver l'itinéraire » is rebuilt in planning (with VoltNav's charging stops, which can take a minute): its
 * points, saved at the keep, must survive a process death during that rebuild (campaign 3: the kept route was lost).
 */
object KeptRoute {
    /**
     * True to write the route's points as they are now instead of Organic Maps' rule (which deletes them until the
     * route is built). [keptRebuilding] is true while the planned route is a live trip's ([TripKeeper.tripRoute]): set
     * at the keep, a resume or a restore in planning.
     */
    @JvmStatic
    fun keepSavedPoints(keptRebuilding: Boolean, navigating: Boolean, planning: Boolean, built: Boolean): Boolean =
        keptRebuilding && planning && !navigating && !built
}

/**
 * What « Reprendre » does with an offered trip: its route comes back in planning, and only a tap on « Démarrer » on
 * the plan then shown starts the guidance. The trip's vehicle comes back when it is still in the garage.
 */
data class ResumePlan(
    /** Vehicle to select before planning, or null to keep the current one. */
    val selectVehicleId: String?,
    /** The trip's vehicle is no longer in the garage: planned with the current one, which must be said. */
    val vehicleGone: Boolean,
    /** VoltNav's charging stops still ahead (lat, lon, charger id), in route order. */
    val chargeStops: List<Triple<Double, Double, String>>,
    val pinnedIds: List<String>,
    val excludedIds: List<String>,
) {
    companion object {
        @JvmStatic
        fun of(s: TripSnapshot, garageIds: Collection<String>, selectedId: String?): ResumePlan = ResumePlan(
            selectVehicleId = s.vehicleId?.takeIf { it != selectedId && it in garageIds },
            vehicleGone = s.vehicleId != null && s.vehicleId !in garageIds,
            chargeStops = s.stopsLeft.mapNotNull { st -> st.chargeId?.let { Triple(st.lat, st.lon, it) } },
            pinnedIds = s.pinnedIds,
            excludedIds = s.excludedIds,
        )
    }
}

/**
 * A route built in planning to another destination replaces the interrupted or kept trip: it never comes back.
 */
fun TripSnapshot.supersededBy(finishLat: Double, finishLon: Double): Boolean {
    if (status == TripSnapshot.Status.FINISHED) return false
    return !samePlace(finishLat to finishLon, destination.lat to destination.lon)
}

/**
 * The [restored] route points are this trip as it was saved: same destination and same stops still ahead, in order.
 * Points and trip are two files, and a death may come between their writes. While guiding, the points are the newer
 * ones: stops passed since the last save are missing at the front.
 */
fun TripSnapshot.holds(restored: RestoredRoute): Boolean {
    val (lat, lon) = restored.finish
    if (!samePlace(lat to lon, destination.lat to destination.lon)) return false
    val passed = stopsLeft.size - restored.stops.size
    if (passed < 0 || (passed > 0 && !guiding)) return false
    return stopsLeft.drop(passed).zip(restored.stops).all { (saved, now) -> samePlace(saved.lat to saved.lon, now) }
}

/** One place for the route: two destinations further apart are two trips, however close. */
private const val SAME_PLACE_KM = 0.03

private fun samePlace(a: Pair<Double, Double>, b: Pair<Double, Double>) =
    Geo.distanceKm(a.first, a.second, b.first, b.second) <= SAME_PLACE_KM
