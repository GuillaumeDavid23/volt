package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile

/** Why a charge is proposed while driving. */
enum class ChargeNeed {
    NONE,

    /** The car arrives, under the reserve the driver wants. */
    COMFORT,

    /** The car may not arrive. */
    BREAKDOWN,
}

/**
 * A charge to add to the trip being driven, worked out on the route still ahead.
 *
 * @param arrivalWithoutPercent estimated level at [atStop] or the destination if nothing changes.
 * @param atStop that level is the one at the next planned charging stop, not at the destination.
 * @param added stops to add, in route order, [StationOnRoute.routeKm] counted from the car; the stops already on the
 * route stay. Empty when no known station helps ([need] is then [ChargeNeed.BREAKDOWN]).
 * @param arrivalPercent estimated level at the destination with them.
 * @param backup another station the car can reach, if the first one is taken or out of order.
 */
data class ChargeProposal(
    val need: ChargeNeed,
    val arrivalWithoutPercent: Double,
    val atStop: Boolean,
    val added: List<ChargeStop>,
    val arrivalPercent: Double?,
    val detourS: Double,
    val backup: StationOnRoute? = null,
) {
    val first: ChargeStop? get() = added.firstOrNull()

    /** Estimated level at the destination with the first [count] stops only; null when it is not the one judged. */
    fun arrivalWith(count: Int): Double? = arrivalWithoutPercent.takeUnless { atStop }
        ?.plus(added.take(count).sumOf { it.departureSocPercent - it.arrivalSocPercent })

    /**
     * The same proposal [drivenKm] further, with the arrival estimated now; null once its station is too close to
     * turn to ([EnRouteChargePlanner.MIN_AHEAD_KM] is for new ones), or once the battery fell so much that it no longer
     * brings the car there: another one is then looked for.
     */
    fun after(drivenKm: Double, need: ChargeNeed, now: ArrivalNow): ChargeProposal? {
        val moved = added.map { it.copy(stationOnRoute = it.stationOnRoute.closer(drivenKm)) }
        if (moved.isNotEmpty() && moved.first().stationOnRoute.routeKm < LAST_TURN_KM) return null
        val change = now.percent - arrivalWithoutPercent
        val levels = listOfNotNull(first?.arrivalSocPercent, arrivalPercent)
        if (change <= -WORSE_POINTS && levels.any { it + change < ChargeWatch.RISK_PERCENT }) return null
        return copy(
            need = need,
            arrivalWithoutPercent = now.percent,
            added = moved,
            arrivalPercent = arrivalPercent?.let { it + change },
            backup = backup?.closer(drivenKm)?.takeIf { it.routeKm >= LAST_TURN_KM },
        )
    }

    private fun StationOnRoute.closer(km: Double) = copy(routeKm = routeKm - km)

    private companion object {
        const val LAST_TURN_KM = 0.5

        /** Less than this is the estimate moving, not a proposal gone wrong. */
        const val WORSE_POINTS = 1.0
    }
}

/**
 * The trip as the arrival estimate sees it now.
 *
 * @param percent estimated level at the next planned charging stop ([atStop]) or at the destination.
 * @param prudentPercent the same if the rest costs more than expected.
 */
data class ArrivalNow(
    val atMs: Long,
    val remainingKm: Double,
    val percent: Double,
    val prudentPercent: Double,
    val atStop: Boolean = false,
    /** Which stop, as in [fr.hexoria.volt.ev.nav.StopAhead.stopId]; null when not told. */
    val stopId: String? = null,
)

/** A planned charge [km] ahead, up to [toPercent]. */
data class ChargeAhead(val km: Double, val toPercent: Double)

/**
 * Decides when a trip being driven needs a charge, and when to say it. Two different things: stations are looked for
 * as soon as the arrival falls short ([Verdict.SEARCH], silent), and the driver is told once that lasts, or at once
 * when the last useful station is close ([Verdict.PROPOSE]).
 *
 * A trip started knowingly under the reserve (the driver saw it before leaving) is not questioned again unless it
 * gets worse; a level the preparation did not show was never accepted. After « Continuer », only a clearly worse
 * arrival or a real breakdown risk asks again.
 *
 * @param planned level the driver saw before leaving, at the next stop (true) or the destination (false); null when
 * nothing was shown, and the first estimate then stands for it.
 */
class ChargeWatch(
    private val reservePercent: Double,
    private val stopReservePercent: Double,
    private val planned: (atStop: Boolean) -> Double? = { null },
) {
    enum class Verdict { NOTHING, SEARCH, PROPOSE, WITHDRAW }

    private var startPercent = Double.NaN
    private var startAtStop = false
    private var asPlanned = true
    private var shortSinceMs: Long? = null
    private var shortSinceKm = 0.0
    private var riskSinceMs: Long? = null
    private var fineSinceMs: Long? = null
    private var proposed = false
    private var refused: Pair<ChargeNeed, Double>? = null

    /** The need behind the last verdict. */
    var need: ChargeNeed = ChargeNeed.NONE
        private set

    /**
     * @param lastStationKm distance to the last station the car can still use, from the latest search; null before
     * one or without any.
     */
    fun update(now: ArrivalNow, lastStationKm: Double?): Verdict {
        noteStart(now)
        need = needOf(now)
        if (need == ChargeNeed.NONE) return fine(now)
        fineSinceMs = null
        val since = shortSinceMs ?: now.atMs.also {
            shortSinceMs = it
            shortSinceKm = now.remainingKm
        }
        riskSinceMs = if (need == ChargeNeed.BREAKDOWN) riskSinceMs ?: now.atMs else null
        if (!worthAsking(now)) return Verdict.NOTHING
        val lastChance = lastStationKm != null && lastStationKm <= LAST_CHANCE_KM
        proposed = proposed || lastChance || lasted(now, since)
        return if (proposed) Verdict.PROPOSE else Verdict.SEARCH
    }

    /**
     * [now] is under the floor on a route just changed ([BuiltRouteCheck]): known at once, not a trend to wait for.
     * Nothing only when the driver already said to go on.
     */
    fun uncovered(now: ArrivalNow): Verdict {
        need = ChargeNeed.BREAKDOWN
        if (!worthAsking(now)) return Verdict.NOTHING
        proposed = true
        return Verdict.PROPOSE
    }

    private fun lasted(now: ArrivalNow, shortSince: Long): Boolean = when (need) {
        ChargeNeed.BREAKDOWN -> now.atMs - (riskSinceMs ?: now.atMs) >= RISK_LASTS_MS
        else -> now.atMs - shortSince >= SHORT_LASTS_MS && shortSinceKm - now.remainingKm >= SHORT_LASTS_KM
    }

    /** « Continuer ». */
    fun refused(percent: Double) {
        refused = need to percent
        proposed = false
    }

    /** A stop was added, or the route changed: the next arrival is judged afresh. */
    fun restart() {
        startPercent = Double.NaN
        asPlanned = false
        clear()
        refused = null
    }

    private fun noteStart(now: ArrivalNow) {
        if (startPercent.isFinite() && startAtStop == now.atStop) return
        startPercent = (if (asPlanned) planned(now.atStop) else null) ?: now.percent
        startAtStop = now.atStop
    }

    private fun needOf(now: ArrivalNow): ChargeNeed {
        val reserve = if (now.atStop) stopReservePercent else reservePercent
        val known = if (startPercent < reserve) startPercent - WORSE_THAN_KNOWN else reserve
        // Once short, it takes a little more than the limit to be fine again: no flicker around it.
        val limit = if (shortSinceMs != null) known + BACK_TO_FINE else known
        return when {
            now.percent < RISK_PERCENT || now.prudentPercent < RISK_PRUDENT_PERCENT -> ChargeNeed.BREAKDOWN
            now.percent < limit -> ChargeNeed.COMFORT
            else -> ChargeNeed.NONE
        }
    }

    private fun fine(now: ArrivalNow): Verdict {
        riskSinceMs = null
        val since = fineSinceMs ?: now.atMs.also { fineSinceMs = it }
        if (shortSinceMs == null || now.atMs - since < FINE_LASTS_MS) return Verdict.NOTHING
        val shown = proposed
        clear()
        return if (shown) Verdict.WITHDRAW else Verdict.NOTHING
    }

    private fun worthAsking(now: ArrivalNow): Boolean {
        val (level, percent) = refused ?: return true
        val becameRisk = need == ChargeNeed.BREAKDOWN && level == ChargeNeed.COMFORT
        return becameRisk || now.percent <= percent - WORSE_THAN_REFUSED
    }

    private fun clear() {
        shortSinceMs = null
        riskSinceMs = null
        fineSinceMs = null
        proposed = false
    }

    companion object {
        /** Under this the car may not arrive: a detour, a headwind or a closed road takes as much. */
        const val RISK_PERCENT = 5.0
        const val RISK_PRUDENT_PERCENT = 2.0

        /** An arrival estimate moves by about a point; two minutes and two kilometres short is a trend. */
        const val SHORT_LASTS_MS = 120_000L
        const val SHORT_LASTS_KM = 2.0
        const val RISK_LASTS_MS = 30_000L
        const val FINE_LASTS_MS = 60_000L
        const val BACK_TO_FINE = 1.0

        /** The last useful station this close: said now, trend or not. About five minutes to decide. */
        const val LAST_CHANCE_KM = 8.0
        const val WORSE_THAN_KNOWN = 2.0
        const val WORSE_THAN_REFUSED = 3.0
    }
}

/**
 * Finds the charge to add on the route still ahead, with the planner used before leaving: same station preferences,
 * prices, detours and charging curve. Pure: the app gives the route, the stations and what the trip showed so far.
 *
 * @param estimator with the trip's own ratio ([EnergyConsumptionEstimator.withTripRatio]), so the plan and the arrival
 * on screen tell the same story.
 */
class EnRouteChargePlanner(
    private val profile: VehicleProfile,
    private val estimator: EnergyConsumptionEstimator,
    private val prefs: PlannerPreferences,
) {
    /**
     * @param rest route still ahead.
     * @param arrivalPercent level at the destination without charging, as shown.
     * @param stations along [rest], [StationOnRoute.routeKm] from the car.
     * @param planned the charging stops already on the route: kept.
     */
    class Request(
        val rest: List<RouteSegment>,
        val arrivalPercent: Double,
        val stations: List<StationOnRoute>,
        val planned: List<StationOnRoute> = emptyList(),
    )

    /** Level the car has now for the planner: the one that gives the arrival on screen (gauge lag included). */
    private fun startPercent(r: Request): Double =
        (r.arrivalPercent + points(estimator.routeKwh(r.rest))).coerceIn(0.0, FULL)

    /** Level on arriving [km] ahead on [Request.rest], without charging. */
    fun percentAt(r: Request, km: Double): Double {
        val done = ChargeReplanner.remaining(r.rest, km)
        return r.arrivalPercent + points(estimator.routeKwh(done))
    }

    /**
     * The estimate [km] ahead (the next planned stop) from the one at the destination without charging: the level at
     * the destination plus what is saved by stopping there, the doubt shared by energy.
     */
    fun at(rest: List<RouteSegment>, km: Double, destination: ArrivalNow): ArrivalNow {
        val total = estimator.routeKwh(rest)
        val beyond = estimator.routeKwh(ChargeReplanner.remaining(rest, km))
        val level = destination.percent + points(beyond)
        val share = if (total > 0) ((total - beyond) / total).coerceIn(0.0, 1.0) else 1.0
        val doubt = (destination.percent - destination.prudentPercent) * share
        return ArrivalNow(destination.atMs, km, level, level - doubt, atStop = true)
    }

    /**
     * Level at the destination with the planned [charges] ahead, from the level now: each stop charges up to its
     * planned level, or not at all when the car already has more. [destination] is the arrival without charging. It is
     * also the answer, under zero, when the battery is empty before one of the stops: a charge out of reach is none.
     */
    fun afterCharges(rest: List<RouteSegment>, charges: List<ChargeAhead>, destination: ArrivalNow): Double {
        val gained = charges.sortedBy { it.km }.fold(0.0) { gained, stop ->
            val arrival = at(rest, stop.km, destination).percent + gained
            if (arrival <= 0) return minOf(arrival, destination.percent)
            gained + (stop.toPercent - arrival).coerceAtLeast(0.0)
        }
        return destination.percent + gained
    }

    /** Distance to the last station the car reaches with a margin; null without any. */
    fun lastStationKm(r: Request): Double? =
        openThen(r, usable(r, MIN_KW)).filter { reachable(r, it) }.let(::withoutSlow).maxOfOrNull { it.routeKm }

    fun propose(r: Request, need: ChargeNeed, now: ArrivalNow): ChargeProposal {
        val plan = plan(r)
        val planned = r.planned.map { it.station.id }.toSet()
        val added = plan?.stops.orEmpty().filter { it.stationOnRoute.station.id !in planned }
        return ChargeProposal(
            need = need,
            arrivalWithoutPercent = now.percent,
            atStop = now.atStop,
            added = added,
            arrivalPercent = plan?.arrivalSocPercent?.takeIf { added.isNotEmpty() },
            detourS = added.sumOf { it.stationOnRoute.detourS(prefs.detourSpeedKmh) },
            backup = added.firstOrNull()?.let { backup(r, it.stationOnRoute) },
        )
    }

    /**
     * A stop that brings the arrival comfortably above the reserve when the battery allows it (stopping for three
     * points is not worth it), else just to it; slower chargers only when no fast one makes the trip possible, and
     * those the driver hides ([SlowChargers]) last of all.
     */
    private fun plan(r: Request): ChargePlan? {
        val planner = EVRoutePlanner(profile, estimator)
        val pinned = prefs.copy(
            pinnedStationIds = prefs.pinnedStationIds + r.planned.map { it.station.id },
            strictArrivalReserve = true,
        )
        val stations = (r.planned + usable(r, 0.0)).distinctBy { it.station.id }
        val wanted = if (prefs.choice.hideSlow) stations.filterNot { SlowChargers.isSlow(it.station) } else stations
        val start = startPercent(r)
        val comfortable = pinned.copy(arrivalMinSocPercent = prefs.arrivalMinSocPercent + COMFORT_POINTS)
        return sequenceOf(
            comfortable to wanted,
            pinned to wanted,
            pinned.copy(minStationPowerKw = SLOW_KW) to wanted,
            pinned.copy(minStationPowerKw = MIN_KW) to wanted,
            pinned.copy(minStationPowerKw = MIN_KW) to stations,
        ).take(if (prefs.choice.hideSlow) TRIES + 1 else TRIES)
            .map { (wish, among) -> planner.plan(r.rest, start, among, wish) }
            .firstOrNull { it.feasible && !it.pinnedDropped }
    }

    /** The most powerful other station within reach, near the first or a little further. */
    private fun backup(r: Request, chosen: StationOnRoute): StationOnRoute? = openThen(r, usable(r, SLOW_KW))
        .filter { it.station.id != chosen.station.id && it.routeKm >= chosen.routeKm - BACKUP_BEFORE_KM }
        .filter { ChargeReplanner.isAt(it.station.lat, it.station.lon, chosen).not() && reachable(r, it) }
        .let(::withoutSlow)
        .minByOrNull { it.routeKm + it.detourKm + if (it.farSide || it.accessToConfirm) BACKUP_DOUBT_KM else 0.0 }

    /** [stations] without the slow ones the driver hides, unless there is nothing else. */
    private fun withoutSlow(stations: List<StationOnRoute>): List<StationOnRoute> =
        stations.takeIf { prefs.choice.hideSlow }?.filterNot { SlowChargers.isSlow(it.station) }
            ?.ifEmpty { null } ?: stations

    private fun reachable(r: Request, s: StationOnRoute): Boolean {
        val detour = estimator.segmentKwh(RouteSegment(s.detourKm / 2, prefs.detourSpeedKmh)).takeIf { s.detourKm > 0 }
        return percentAt(r, s.routeKm) - points(detour ?: 0.0) >= ChargeWatch.RISK_PERCENT
    }

    /** Without those declared closed when the car gets there. */
    private fun openThen(r: Request, stations: List<StationOnRoute>): List<StationOnRoute> {
        val times = PassingTimes(r.rest, emptyList(), prefs)
        return stations.filterNot { times.closed(it) }
    }

    private fun usable(r: Request, minKw: Double) = r.stations.filter {
        it.routeKm >= MIN_AHEAD_KM && it.station.powerForKw(profile).let { kw -> kw > 0 && kw >= minKw } &&
            it.station.availability != Availability.OUT_OF_SERVICE
    }

    private fun points(kwh: Double) = kwh / profile.usableCapacityKwh * FULL

    companion object {
        /** [segments] up to [km]. */
        fun until(segments: List<RouteSegment>, km: Double): List<RouteSegment> {
            var left = km
            return segments.mapNotNull { s ->
                val part = minOf(s.lengthKm, left)
                left -= part
                val climb = s.elevationDeltaM * part / s.lengthKm
                if (part <= 0) null else s.copy(lengthKm = part, elevationDeltaM = climb)
            }
        }

        /** Closer than this there is no time to read, answer and turn. */
        const val MIN_AHEAD_KM = 2.0

        /** Points above the reserve a stop aims for. */
        const val COMFORT_POINTS = 8.0
        const val SLOW_KW = 20.0
        const val MIN_KW = 7.0
        private const val TRIES = 4
        private const val BACKUP_BEFORE_KM = 3.0
        private const val BACKUP_DOUBT_KM = 10.0
        private const val FULL = 100.0
    }
}
