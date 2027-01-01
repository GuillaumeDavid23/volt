package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.PhysicsEnergyModel
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.headingDeg
import fr.hexoria.volt.ev.range.EnergySegment

/**
 * Keeps a battery level between two reliable readings, with or without navigation: the last level that was usable
 * (OBD2 measure validated or typed value), minus the energy of the distance driven since, from GPS fixes
 * and the consumption model. Tagged [DataOrigin.ESTIMATED] / [DataTrust.ESTIMATED], never shown as a measure.
 * Simulator readings never anchor it: once the simulator stops, its level would come back as a real estimate.
 *
 * Confidence falls as data ages: the uncertainty starts from the anchor's, grows with the energy used
 * ([MODEL_ERROR]), with time without GPS ([UNKNOWN_POINTS_PER_MIN]: the car may be moving unseen) and slowly while
 * parked ([PARKED_POINTS_PER_HOUR]). Beyond [MAX_UNCERTAINTY_POINTS] unseen or parked, the estimate becomes stale. The
 * driving followed by GPS never makes it so: its error is at most [MODEL_ERROR] of the battery, and an unsure level is
 * needed most when it is low. Time without GPS that the car spent parked is not unseen ([Stood]). Each new reliable
 * reading re-anchors it ([anchor]), so an OBD2 measure corrects the estimate as soon as it arrives.
 *
 * @param kwhFor energy of a stretch just driven, with its speed and, when the positions are known, its place and its
 * heading: [VoltVehicle.followedKwh] adds the weather and the climbs the route counts there.
 * @param capacityKwh nominal usable capacity of the current vehicle (catalogue). Points are converted with the
 * [BatteryCapacity] of the anchor reading (checked energy or validated SoH when it has them), the same one the range
 * and the arrival use; the estimate carries it ([BatteryState.capacity]) so its points keep their kWh value.
 * @param rawKwhFor the same energy without learned correction, reported to the learning ([EnergySegment]).
 * @param standingKwh energy of a time in ms not driving at a place, raw or not ([VoltVehicle.standingKwh]).
 * @param limits how low the car lets its battery go and how unsure a level may be, for the current vehicle.
 */
class SocEstimator(
    private val kwhFor: (RouteSegment) -> Double,
    private val capacityKwh: () -> Double,
    private val clock: () -> Long = System::currentTimeMillis,
    private val rawKwhFor: ((RouteSegment) -> Double)? = null,
    private val standingKwh: (Double, Position?, Boolean) -> Double = { _, _, _ -> 0.0 },
    private val limits: () -> Limits = { Limits() },
) : BaseVehicleDataProvider() {
    private var anchorSoc = Double.NaN
    private var anchorUncertainty = 0.0

    /** Error of the drive followed before a [resume]: it adds to the uncertainty, it does not end the estimate. */
    private var anchorFollowed = 0.0
    private var anchorMs = 0L

    /** Time of the reliable reading the estimate comes from, carried through restarts and vehicle switches. */
    private var anchorSourceMs = 0L
    private var usedKwh = 0.0
    private var rawKwh = 0.0
    private var driveS = 0.0
    private var km = 0.0
    private var unknownMs = 0L

    /** A charge nobody confirmed ([BatteryState.toConfirm]). */
    private var chargeDoubt = false

    /** Until when [unknownMs] counts the time before the first fix. */
    private var unseenSinceMs = 0L

    /** Time of the last fix on the fixes' own clock (monotonic), only to measure the gap to the next fix. */
    private var lastFixMs: Long? = null

    /**
     * Wall-clock time ([clock]) of the last fix. Fix times are monotonic (elapsed since boot) while readings and [clock]
     * are wall-clock: comparing them gave « ±14979497 points » (55 years without GPS) after an interrupted trip.
     */
    private var lastFixAtMs: Long? = null
    private var anchorReading: BatteryState? = null
    private var anchorCapacity: BatteryCapacity? = null

    /**
     * Called with each stretch between two reliable levels (consumption learning, Smart Range), outside the lock.
     * Not called for the first level after [clear].
     */
    @Volatile
    var onSegment: ((EnergySegment) -> Unit)? = null

    override fun start() = Unit

    override fun stop() = Unit

    // Listeners (the priority hub) run outside this object's lock: each public call computes under the lock, then
    // publishes, so a hub calling back into [anchor] cannot deadlock with a GPS fix arriving at the same time.

    /** Restarts from a reliable [reading]. Estimates, simulated, stale or display-only readings are ignored. */
    fun anchor(reading: BatteryState) {
        var segment: EnergySegment? = null
        val published = synchronized(this) {
            val previous = anchorReading
            val result = anchorLocked(reading)
            if (previous != null && anchorReading === reading) {
                segment = EnergySegment(
                    previous,
                    reading,
                    lastUsedKwh,
                    lastKm,
                    lastUnknownMs,
                    lastDriveS,
                    lastRawKwh.takeIf { rawKwhFor != null },
                )
            }
            result
        }
        emit(published)
        segment?.let { s -> onSegment?.invoke(s) }
    }

    private var lastUsedKwh = 0.0
    private var lastRawKwh = 0.0
    private var lastDriveS = 0.0
    private var lastKm = 0.0
    private var lastUnknownMs = 0L

    /**
     * The driver agreed with an estimate (« toujours à 58 % ? Oui »): [publish] anchors on it, as sure as a typed
     * level, but it started as VoltNav's own figure, so nothing is learned from the stretches before and after it.
     */
    fun agree(publish: () -> Unit) {
        synchronized(this) { anchorReading = null }
        publish()
        synchronized(this) { anchorReading = null }
    }

    /**
     * The car is, or was just, plugged in: nothing is learned from the stretch up to the next level. Typed on leaving
     * at 80 % after a start at 100 %, it would teach that the way to the charger took 20 points.
     */
    fun charged() = synchronized(this) { anchorReading = null }

    /**
     * A probable charge nobody confirmed: the level goes on as if the car had not charged, never better than the truth,
     * and says that it is to be confirmed. Losing it left the driver without a battery until the destination.
     */
    fun doubt() = doubt(true)

    /** The driver said that the car did not charge. */
    fun notCharged() = doubt(false)

    private fun doubt(doubt: Boolean) = emit(
        synchronized(this) {
            if (!anchorSoc.isFinite()) return@synchronized null
            if (doubt) anchorReading = null
            takenUp = null
            chargeDoubt = doubt
            update(clock())
        },
    )

    /**
     * One GPS fix. [stood] is where the car stood last, if it did ([Stood]). A gap longer than
     * [MAX_FIX_GAP_MS] adds uncertainty; the way between the two positions [at], as the crow flies, is counted too:
     * a car out of a tunnel used to have more battery than one that drove above it.
     */
    fun onFix(speedMps: Double, timeMs: Long, at: Position? = null, stood: Stood? = null) =
        emit(synchronized(this) { fixLocked(speedMps, timeMs, at, stood) })

    /** Where a fix is, in degrees. */
    data class Position(val lat: Double, val lon: Double)

    /**
     * The car was seen standing at [at] since [sinceMs] (wall clock) and not leaving. Found there again after a time
     * without GPS, it did not drive meanwhile: a level typed 20 min before leaving, with VoltNav closed in between, was
     * lost 2 min down the road. After [MAX_STOOD_MS] it may have gone and come back, or charged: the level goes on, to
     * be confirmed.
     */
    data class Stood(val at: Position, val sinceMs: Long)

    /** Where the car was last seen, at [atMs] (wall clock): kept with the estimate for [resume]. */
    data class Seen(val at: Position, val atMs: Long)

    val lastSeen: Seen? get() = synchronized(this) { seen }

    /** Re-evaluates the uncertainty (time without GPS counts too). */
    override fun refresh() = emit(synchronized(this) { if (anchorSoc.isFinite()) update(clock()) else null })

    /** Forgets everything (another vehicle). */
    fun clear() {
        synchronized(this) {
            anchorSoc = Double.NaN
            openedWay = null
            seen = null
            chargeDoubt = false
            takenUp = null
            anchorReading = null
            anchorCapacity = null
        }
        invalidate()
    }

    /**
     * Whether [level] still helps after a few minutes of driving. A typed level expires sooner then, and only this
     * estimate follows it: typed long ago without any position since, it would leave the guidance without a level.
     *
     * Only the doubt that makes the estimate lost counts, not the one of a long way followed. A way driven with VoltNav
     * closed is about to be told by the route ([wayDriven]); it is not a charge to ask about.
     */
    fun carriesOn(level: BatteryState): Boolean {
        val told = synchronized(this) { awaitsPosition(clock()) || openedWay?.doubtBefore == false }
        if (told) return level.usableAt(clock())
        if (level.toConfirm) return false
        if (level.origin != DataOrigin.MANUAL && level.origin != DataOrigin.ESTIMATED) return true
        val next = lastBattery?.takeIf { it.usableAt(clock()) }?.unseenPoints ?: return false
        return next + HEADROOM_POINTS <= limits().maxUncertaintyPoints
    }

    private fun emit(reading: BatteryState?) {
        if (reading != null) publish(ConnectionState.CONNECTED, reading)
    }

    private fun anchorLocked(reading: BatteryState): BatteryState? {
        val now = clock()
        val carried = reading.origin == DataOrigin.ESTIMATED || reading.origin == DataOrigin.SIMULATED
        if (carried || !reading.usableAt(now)) return null
        if (anchorSoc.isFinite() && reading.timestampMs <= anchorMs) return null
        lastUsedKwh = usedKwh
        lastRawKwh = rawKwh
        lastDriveS = driveS
        lastKm = km
        val gap = lastFixAtMs?.let { reading.timestampMs - it } ?: 0L
        lastUnknownMs = unknownMs + if (gap > MAX_FIX_GAP_MS) gap else 0L
        anchorReading = reading
        anchorCapacity = BatteryCapacity.of(capacityKwh(), reading)
        anchorSoc = reading.socPercent
        openedWay = null
        resumed = false
        chargeDoubt = false
        takenUp = null
        anchorFollowed = 0.0
        anchorUncertainty = when (reading.trust) {
            DataTrust.VALIDATED_ON_VEHICLE -> MEASURED_POINTS
            DataTrust.APPROVED_BY_DRIVER -> APPROVED_POINTS
            else -> TYPED_POINTS
        }
        anchorMs = reading.timestampMs
        anchorSourceMs = reading.sourceTimeMs
        usedKwh = 0.0
        rawKwh = 0.0
        driveS = 0.0
        km = 0.0
        unknownMs = maxOf(0L, now - reading.timestampMs)
        unseenSinceMs = now
        lastFixMs = null
        seen = null
        lastFixAtMs = null
        lastPublished = null
        return update(now)
    }

    /**
     * Carries on from an estimate this vehicle had before another one was selected (A7): same level, same
     * uncertainty, same time, still tagged as an estimate, its uncertainty growing from there. Not a reliable reading:
     * no learning segment ends on it, and any reliable reading replaces it. With [seenAt], where the car was then, the
     * way driven with VoltNav closed is taken off at the next position.
     */
    fun resume(estimate: BatteryState, seenAt: Seen? = null) {
        val published = synchronized(this) {
            val now = clock()
            val error = estimate.uncertaintyPoints
            if (estimate.origin != DataOrigin.ESTIMATED || error == null || estimate.timestampMs > now) {
                return@synchronized null
            }
            takenUp = seenAt?.let { TakenUp(estimate, error, it, now) }
            takeUp(estimate, error, seenAt, now)
            update(now)
        }
        emit(published)
    }

    private class TakenUp(val estimate: BatteryState, val error: Double, val seenAt: Seen, val atMs: Long)

    private var takenUp: TakenUp? = null

    /** The level comes from before VoltNav was closed ([resume]), not from a reading given since. */
    private var resumed = false

    private fun takeUp(estimate: BatteryState, error: Double, seenAt: Seen?, now: Long) {
        anchorReading = null
        anchorCapacity = estimate.capacity
        anchorSoc = estimate.socPercent
        openedWay = null
        resumed = true
        chargeDoubt = estimate.toConfirm
        anchorUncertainty = (estimate.unseenPoints ?: error).coerceIn(0.0, error)
        anchorFollowed = error - anchorUncertainty
        anchorMs = estimate.timestampMs
        anchorSourceMs = estimate.sourceTimeMs
        usedKwh = 0.0
        rawKwh = 0.0
        driveS = 0.0
        km = 0.0
        unknownMs = now - estimate.timestampMs
        unseenSinceMs = now
        lastFixMs = null
        seen = seenAt
        lastFixAtMs = null
        lastPublished = null
    }

    /**
     * Just opened again, a phone may first give the position it had before VoltNav was closed, with its old time or as
     * if it was new. No car drives from there to [at] in that time: the first true position is this one, and the way
     * is counted again from where the car was last seen. A level given since opening is that of the true position:
     * nothing is taken off it.
     */
    private fun openedElsewhere(at: Position?, timeMs: Long) {
        val now = clock()
        val start = takenUp?.takeIf { now - it.atMs <= WAY_AWAITED_MS }
        takenUp = start
        val from = seen?.at ?: return
        val last = lastFixMs ?: return
        if (at == null || near(from, at)) return
        val km = Geo.distanceKm(from.lat, from.lon, at.lat, at.lon)
        fun drivenIn(ms: Long) = ms > 0 && km / (ms / MS_PER_HOUR) <= MAX_CAR_KMH
        val dt = timeMs - last
        if (start != null) {
            if (dt > MAX_FIX_GAP_MS || !drivenIn(dt)) takeUp(start.estimate, start.error, start.seenAt, now)
            return
        }
        val typedJustNow = !resumed && now - unseenSinceMs <= WAY_AWAITED_MS
        if (typedJustNow && !drivenIn(now - (lastFixAtMs ?: now))) {
            lastFixMs = null
            seen = null
        }
    }

    private fun fixLocked(speedMps: Double, timeMs: Long, at: Position?, stood: Stood?): BatteryState? {
        if (!anchorSoc.isFinite() || !speedMps.isFinite() || speedMps < 0) return null
        openedElsewhere(at, timeMs)
        val last = lastFixMs
        val from = seen
        val unseenFromMs = lastFixAtMs ?: anchorMs
        lastFixMs = timeMs
        if (last == null && at != null) opened(from, at, stood)
        seen = at?.let { Seen(it, clock()) }
        lastFixAtMs = clock()
        if (last != null && timeMs > last) {
            val dt = timeMs - last
            if (dt <= MAX_FIX_GAP_MS) {
                val stepKm = speedMps * dt / MS_PER_S / M_PER_KM
                drove(stepKm, dt, from?.at, at)
                stood(stepKm, dt, at)
            } else {
                unknownMs += dt
                if (at != null) backAfter(dt, from, at, stood, unseenFromMs)
            }
        }
        return update(clock())
    }

    private fun backAfter(dt: Long, from: Seen?, at: Position, stood: Stood?, unseenFromMs: Long) {
        if (from != null) unseen(from.at, at, dt)
        if (stood != null) foundAgain(stood, at, unseenFromMs, first = false)
    }

    /**
     * The first position since the level was given or taken up again. Where the car was last seen, it stood there
     * meanwhile, as [Stood] says it. Elsewhere, VoltNav was closed on the road:
     * the way from where the car was last is taken off, or the level would come back better than it is. As the crow
     * flies times [ROAD_FACTOR], since the route followed then is no longer known.
     */
    private fun opened(from: Seen?, at: Position, stood: Stood?) {
        val waited = clock() - unseenSinceMs
        if (waited > MAX_FIX_GAP_MS) unknownMs += waited
        lastFixAtMs = clock()
        val start = from ?: stood?.let { Seen(it.at, maxOf(it.sinceMs, anchorMs)) } ?: return
        openedWay = null
        val before = usedKwh
        val wayKm = unseen(start.at, at, clock() - start.atMs, ROAD_FACTOR)
        if (wayKm > MAX_GUESSED_KM) {
            if (resumed) openedWay = OpenedWay(wayKm, usedKwh - before, chargeDoubt, clock())
            // It drove all that time, without a stop long enough to charge: nothing else is unseen.
            val tookMs = clock() - start.atMs
            if (wayKm * ROAD_FACTOR >= tookMs / MS_PER_HOUR * ON_THE_ROAD_KMH) unknownMs = maxOf(0L, unknownMs - tookMs)
            chargeDoubt = true
        }
        val there = stood?.takeIf { near(it.at, at) } ?: from?.let { Stood(it.at, it.atMs) } ?: return
        if (there === stood || clock() - there.sinceMs <= MAX_STOOD_MS) foundAgain(there, at, anchorMs, first = true)
    }

    /**
     * Back after a time without GPS, near where the car stood: it was parked, not driving. An estimate taken up again
     * ([first] fix) may carry the same time as an error.
     */
    private fun foundAgain(stood: Stood, at: Position, unseenFromMs: Long, first: Boolean) {
        if (!near(stood.at, at)) return
        val now = clock()
        val stoodMs = now - maxOf(stood.sinceMs, unseenFromMs)
        val sinceLevelMs = now - maxOf(stood.sinceMs, anchorSourceMs)
        if (maxOf(stoodMs, sinceLevelMs) > BatteryState.ESTIMATE_MAX_AGE_MS) return
        val lost = unfollowedPoints(now) > limits().maxUncertaintyPoints
        unknownMs = maxOf(0L, unknownMs - maxOf(0L, stoodMs))
        if (first) {
            val before = maxOf(0L, stood.sinceMs - anchorSourceMs) / MS_PER_MIN * UNKNOWN_POINTS_PER_MIN
            anchorUncertainty = minOf(anchorUncertainty, TYPED_POINTS + before)
        }
        if (lost && maxOf(stoodMs, if (first) sinceLevelMs else 0L) > MAX_STOOD_MS) chargeDoubt = true
    }

    private fun near(a: Position, b: Position) = Geo.distanceKm(a.lat, a.lon, b.lat, b.lon) <= FOUND_WITHIN_KM

    /**
     * The way driven with VoltNav closed as the route tells it, [km]: takes the place of the straight line, when both
     * can be of the same drive. Without it the level stays to confirm.
     */
    fun wayDriven(km: Double) = emit(
        synchronized(this) {
            val way = openedWay ?: return
            if (!km.isFinite() || km < way.straightKm || km > way.straightKm * MAX_ROAD_FACTOR) return
            openedWay = null
            takenUp = null
            val more = km / (way.straightKm * ROAD_FACTOR) - 1
            usedKwh += way.kwh * more
            chargeDoubt = way.doubtBefore
            update(clock())
        },
    )

    private class OpenedWay(val straightKm: Double, val kwh: Double, val doubtBefore: Boolean, val openedAtMs: Long)

    /** The doubt on the level is only that of a way the route may tell in a moment: nothing to ask the driver yet. */
    val awaitsWay: Boolean
        get() = synchronized(this) {
            val way = openedWay
            val told = way != null && !way.doubtBefore && clock() - way.openedAtMs < WAY_AWAITED_MS
            told || awaitsPosition(clock())
        }

    private var openedWay: OpenedWay? = null

    /** @return the kilometres taken off, as the crow flies; 0 when the car stayed. */
    private fun unseen(from: Position, to: Position, dt: Long, roadFactor: Double = 1.0): Double {
        val wayKm = Geo.distanceKm(from.lat, from.lon, to.lat, to.lon)
        val kmh = wayKm / (dt / MS_PER_HOUR)
        // Under the noise of two positions the car stayed; faster than a car, it was carried or the position jumped.
        if (wayKm <= POSITION_NOISE_KM || kmh > MAX_CAR_KMH) return 0.0
        drove(wayKm * roadFactor, dt, from, to)
        return wayKm
    }

    private fun drove(stepKm: Double, dt: Long, from: Position?, to: Position?) {
        km += stepKm
        if (stepKm <= 0) return
        val step = RouteSegment(
            stepKm,
            stepKm / (dt / MS_PER_HOUR),
            headingDeg = if (from != null && to != null) heading(from, to) else Double.NaN,
            lat = to?.lat ?: Double.NaN,
            lon = to?.lon ?: Double.NaN,
        )
        // Negative on a steep way down, which gives energy back, as the route counts it.
        usedKwh += kwhFor(step)
        rawKwhFor?.let { rawKwh += it(step) }
        driveS += dt / MS_PER_S
    }

    /** The part of [dt] that [stepKm] does not explain, even at walking pace: heating and electronics go on. */
    private fun stood(stepKm: Double, dt: Long, at: Position?) {
        val stillMs = dt - stepKm / PhysicsEnergyModel.MIN_SPEED_KMH * MS_PER_HOUR
        if (stillMs <= 0) {
            standingMs = 0.0
            return
        }
        standingMs += stillMs
        if (standingMs > MAX_STANDING_MS) return
        usedKwh += standingKwh(stillMs, at, false)
        rawKwh += if (rawKwhFor != null) standingKwh(stillMs, at, true) else 0.0
    }

    private fun heading(from: Position, to: Position) = headingDeg(from.lat, from.lon, to.lat, to.lon)

    private var lastPublished: BatteryState? = null

    private var seen: Seen? = null

    /** Since the car last drove. */
    private var standingMs = 0.0

    /** The new estimate, or null when nothing visible changed (refresh() runs on every read). */
    private fun update(now: Long): BatteryState? {
        val nominal = capacityKwh()
        if (!(nominal > 0)) return null
        val carried = anchorCapacity?.takeIf { it.nominalUsableKwh == nominal } ?: BatteryCapacity.catalogue(nominal)
        val capacity = carried.effectiveKwh
        val limit = limits()
        val usedPoints = (usedKwh / capacity * 100).let {
            if (limit.floorPercent > 0) it.coerceAtMost(maxOf(0.0, anchorSoc - limit.floorPercent)) else it
        }
        val unfollowed = unfollowedPoints(now)
        // Never more than the whole battery: beyond it the figure means nothing (and is stale long before).
        val uncertainty = (unfollowed + anchorFollowed + usedPoints * MODEL_ERROR).coerceAtMost(MAX_REPORTED_POINTS)
        val unsure = unfollowed > limit.maxUncertaintyPoints
        val lost = unsure && !awaitsPosition(now)
        val soc = (anchorSoc - usedPoints).coerceIn(0.0, 100.0)
        val reading = BatteryState(
            socPercent = soc,
            timestampMs = now,
            origin = DataOrigin.ESTIMATED,
            source = TelemetrySource.ESTIMATE,
            // Too uncertain: kept for display with its age, out of calculations.
            validUntilMs = if (lost) minOf(anchorMs, now - 1) else null,
            trust = DataTrust.ESTIMATED,
            uncertaintyPoints = uncertainty,
            unseenPoints = unfollowed,
            toConfirm = chargeDoubt || (unsure && notFoundYet),
            capacity = carried,
            sourceAtMs = anchorSourceMs,
        )
        val previous = lastPublished
        if (previous != null && sameAs(previous, reading)) return null
        lastPublished = reading
        return reading
    }

    /** Opened again, the car not found yet. */
    private val notFoundYet: Boolean get() = lastFixMs == null && seen != null

    /** The first position will say in a moment whether the time closed was driven ([opened]) or parked. */
    private fun awaitsPosition(now: Long): Boolean {
        val from = seen?.takeIf { notFoundYet && !chargeDoubt } ?: return false
        return now - unseenSinceMs < WAY_AWAITED_MS && now - from.atMs <= BatteryState.MANUAL_MAX_AGE_MS
    }

    private fun unfollowedPoints(now: Long): Double {
        val since = maxOf(0L, now - (lastFixAtMs ?: unseenSinceMs))
        val unseen = (unknownMs + if (since > MAX_FIX_GAP_MS) since else 0L) / MS_PER_MIN
        val parkedHours = maxOf(0L, now - anchorMs) / MS_PER_HOUR
        return anchorUncertainty + unseen * UNKNOWN_POINTS_PER_MIN + parkedHours * PARKED_POINTS_PER_HOUR
    }

    private fun sameAs(a: BatteryState, b: BatteryState): Boolean {
        val sameValidity = (a.validUntilMs != null) == (b.validUntilMs != null)
        val sameSoc = kotlin.math.abs(a.socPercent - b.socPercent) < PUBLISH_STEP_POINTS
        val sameError =
            kotlin.math.abs((a.uncertaintyPoints ?: 0.0) - (b.uncertaintyPoints ?: 0.0)) < PUBLISH_STEP_POINTS
        return a.toConfirm == b.toConfirm && sameValidity && sameSoc && sameError
    }

    /** @param floorPercent level under which the engine takes over: the battery stays there. */
    data class Limits(val floorPercent: Double = 0.0, val maxUncertaintyPoints: Double = MAX_UNCERTAINTY_POINTS) {
        companion object {
            /** Its battery is five times smaller than an electric car's: a point is that much less energy to miss. */
            private const val PLUG_IN_UNCERTAINTY_POINTS = 25.0

            fun of(vehicle: VehicleProfile): Limits = if (vehicle.plugInHybrid) {
                Limits(TripEnergyOutlook.PLUG_IN_FLOOR_PERCENT, PLUG_IN_UNCERTAINTY_POINTS)
            } else {
                Limits()
            }
        }
    }

    companion object {
        const val MEASURED_POINTS = 1.0
        const val APPROVED_POINTS = 1.5
        const val TYPED_POINTS = 2.0

        /** Share of the estimated energy the model may be wrong by: the one the plan of the trip counts on. */
        const val MODEL_ERROR = 0.15

        /** Time without GPS: the car may be moving, about 1 point every 2 min on a motorway. */
        const val UNKNOWN_POINTS_PER_MIN = 0.5

        /** Parked: BMS, 12 V and calibration drift. */
        const val PARKED_POINTS_PER_HOUR = 0.5

        /** Beyond this, the estimate is shown with its uncertainty but not used. */
        const val MAX_UNCERTAINTY_POINTS = 8.0

        /** Uncertainty left to grow when a trip starts: about 13 points of battery used at [MODEL_ERROR]. */
        const val HEADROOM_POINTS = 2.0

        /** Largest uncertainty ever reported: the whole battery. */
        const val MAX_REPORTED_POINTS = 100.0

        const val MAX_FIX_GAP_MS = 30_000L

        /** As long as a typed level holds on a parked car. */
        const val MAX_STOOD_MS = BatteryState.MANUAL_MAX_AGE_MS

        /** VoltNav is often opened again when the car already leaves: as [fr.hexoria.volt.ev.trip.LevelWatch]. */
        private const val FOUND_WITHIN_KM = 1.0

        /** Stopped for longer, the car is probably switched off: a break, a charge nobody told of. */
        const val MAX_STANDING_MS = 5 * 60_000.0

        /** Two positions of a parked car may be that far apart. */
        private const val POSITION_NOISE_KM = 0.2

        /** Roads are not straight: as [RouteCorridor] counts the way to a charger. */
        private const val ROAD_FACTOR = 1.3

        /** The driver takes the trip up and the route is built again. */
        private const val WAY_AWAITED_MS = 3 * 60_000L

        /** Average over the time VoltNav was closed: under it, there may have been a stop. */
        private const val ON_THE_ROAD_KMH = 50.0

        /** Longer than this for the same straight line, it is not the way that was driven. */
        private const val MAX_ROAD_FACTOR = 2.0

        /** A way guessed from a straight line is a point of battery off at most under this; to confirm over it. */
        private const val MAX_GUESSED_KM = 3.0
        private const val MAX_CAR_KMH = 160.0
        private const val PUBLISH_STEP_POINTS = 0.1
        private const val MS_PER_S = 1000.0
        private const val MS_PER_MIN = 60_000.0
        private const val MS_PER_HOUR = 3_600_000.0
        private const val M_PER_KM = 1000.0
    }
}
