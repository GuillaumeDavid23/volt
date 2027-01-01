package fr.hexoria.volt.app

import android.content.Context
import androidx.preference.PreferenceManager
import fr.hexoria.volt.app.notification.VoltChargeNotification
import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeCorrection
import fr.hexoria.volt.ev.charge.ChargeReading
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.ChargingCar
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.OpenSession
import org.json.JSONArray
import org.json.JSONObject

/**
 * The charging session in progress (at most one), kept across app restarts, and the stops of the current trip for the
 * cost (A3-5). Main thread only.
 */
object VoltChargeStore {
    private const val KEY = "volt_charge_session"
    private const val KEY_STOPS = "volt_charge_stops"

    /** The trip the session was started on (absent: outside a trip, or saved before trip ids). */
    private const val KEY_TRIP = "volt_charge_session_trip"
    private const val SEP = ";"
    private const val FIXED_FIELDS = 5
    private const val STOP_ID = 3
    private const val STOP_TRIP = 4
    private const val CAR_ID = "vehicle"
    private const val CAR_KWH = "usableKwh"
    private const val CAR_AC = "maxAcKw"
    private const val CAR_CURVE = "dcCurve"

    /** The car plugged in and its figures: another one selected meanwhile never changes the session. */
    private const val KEY_CAR = "volt_charge_session_car"

    /** What the levels given during the charge changed ([ChargeSession.encodeProgress]). */
    private const val KEY_PROGRESS = "volt_charge_session_progress"

    /** An adapter reads the level every few seconds: one a minute is enough to go on from. */
    private const val MEASURE_EVERY_MS = 60_000L

    private var cached: ChargeSession? = null

    /** The charging figures of the active vehicle (garage, or the historical default profile). */
    @JvmStatic
    fun car(): ChargingCar {
        val p = VoltVehicle.profile
        return ChargingCar(p.usableCapacityKwh, p.dcCurve, p.maxAcKw)
    }

    /** Power changes of the active session, replayed on reload: (time, kW), the first one at the start. */
    private var powers: MutableList<Pair<Long, Double>> = mutableListOf()

    @JvmStatic
    fun active(context: Context): ChargeSession? {
        cached?.let { return it }
        val raw = VoltSavedState.string(context, KEY) ?: return null
        val f = raw.split(SEP)
        val session = runCatching {
            val history = f.drop(FIXED_FIELDS).map { it.split('@').let { (t, kw) -> t.toLong() to kw.toDouble() } }
            ChargeSession(
                savedCar(context) ?: car(),
                ChargerKind.valueOf(f[0]),
                history.first().second,
                ChargeStart(f[1].toDouble(), f[2].toDouble(), f[3].toLong()),
                f[4].toDouble(),
            ).also { s ->
                history.drop(1).forEach { (t, kw) -> s.changeStationPower(kw, t) }
                powers = history.toMutableList()
                s.restoreProgress(VoltSavedState.string(context, KEY_PROGRESS))
            }
        }.getOrNull()
        cached = session
        return session
    }

    /** The open session by the trip it belongs to, null when none is open. */
    @JvmStatic
    fun openSession(context: Context): OpenSession? {
        active(context) ?: return null
        return OpenSession(VoltSavedState.string(context, KEY_TRIP))
    }

    @JvmStatic
    fun start(context: Context, session: ChargeSession) {
        cached = session
        powers = mutableListOf(session.startMs to session.stationKw)
        val tripId = VoltTripResume.liveTripId()
        VoltSavedState.together(context) {
            VoltSavedState.put(context, KEY_TRIP to tripId, KEY_CAR to carJson(context, session.car))
            save(context, session)
            VoltTripResume.onCharging(started = true, tripId)
        }
    }

    /** The open charge goes on with the trip [tripId], prepared while the car was plugged in. */
    internal fun adopt(context: Context, tripId: String) = VoltSavedState.put(context, KEY_TRIP to tripId)

    /** The garage vehicle the open session charges, null when it had none (or was saved before it was kept). */
    internal fun vehicleId(context: Context): String? =
        savedJson(context)?.optString(CAR_ID)?.takeIf { it.isNotEmpty() }

    private fun carJson(context: Context, car: ChargingCar): String = JSONObject()
        .put(CAR_ID, VoltGarage.selected(context)?.id.orEmpty())
        .put(CAR_KWH, car.usableKwh)
        .put(CAR_AC, car.maxAcKw)
        .put(CAR_CURVE, JSONArray(car.dcCurve.points.flatMap { listOf(it.first, it.second) }))
        .toString()

    private fun savedJson(context: Context): JSONObject? =
        VoltSavedState.string(context, KEY_CAR)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private fun savedCar(context: Context): ChargingCar? = savedJson(context)?.let { saved ->
        runCatching {
            val curve = saved.getJSONArray(CAR_CURVE)
            val points = (0 until curve.length() / 2).map { curve.getDouble(2 * it) to curve.getDouble(2 * it + 1) }
            ChargingCar(saved.getDouble(CAR_KWH), ChargingCurve(points), saved.getDouble(CAR_AC))
        }.getOrNull()
    }

    @JvmStatic
    fun changePower(context: Context, session: ChargeSession, kw: Double, nowMs: Long) {
        session.changeStationPower(kw, nowMs)
        powers += nowMs to kw
        save(context, session)
    }

    @JvmStatic
    fun changeTarget(context: Context, session: ChargeSession, soc: Double) {
        session.changeTarget(soc)
        save(context, session)
    }

    fun pause(context: Context, session: ChargeSession, paused: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (paused) session.pause(nowMs) else session.resume(nowMs)
        save(context, session)
    }

    private fun save(context: Context, s: ChargeSession) {
        val fixed = listOf(s.kind.name, s.startSoc, s.start.uncertaintyPoints, s.startMs, s.targetSoc)
        val raw = (fixed + powers.map { (t, kw) -> "$t@$kw" }).joinToString(SEP)
        VoltSavedState.put(context, KEY to raw, KEY_PROGRESS to s.encodeProgress())
        VoltChargeNotification.refresh(context)
    }

    /**
     * The level typed or read on the car since the last call becomes the start of the estimate, saved at once: it
     * lasts longer than the reading, which is forgotten after a while or with the adapter. Null when there is none.
     */
    fun sync(context: Context, nowMs: Long = System.currentTimeMillis()): ChargeCorrection? {
        val session = active(context) ?: return null
        // Once the car has left, a level says nothing of the charge.
        if (VoltLevelQuestions.leftAtMs(context, session) != null) return null
        val level = VoltVehicle.freshBattery(nowMs) ?: return null
        val measured = level.origin == DataOrigin.MEASURED
        if (!measured && level.origin != DataOrigin.MANUAL) return null
        if (level.timestampMs > nowMs) return null
        val before = session.lastReading
        if (measured && before?.measured == true && level.timestampMs - before.atMs < MEASURE_EVERY_MS) return null
        return session.observe(ChargeReading(level.socPercent, level.timestampMs, measured))
            ?.also { save(context, session) }
    }

    /** The session closes, the trip drives on and [stop] is recorded, all in one write. */
    @JvmStatic
    fun end(context: Context, stop: ChargeStopEnergy?) {
        val startMs = active(context)?.startMs
        val tripId = VoltSavedState.string(context, KEY_TRIP)
        VoltSavedState.together(context) {
            cached = null
            VoltTripResume.onCharging(started = false, tripId)
            VoltSavedState.put(context, KEY to null, KEY_TRIP to null, KEY_CAR to null, KEY_PROGRESS to null)
            if (stop != null) record(context, stop, startMs, tripId)
        }
        VoltChargeNotification.refresh(context)
        if (stop != null) VoltChargeOffer.onChargeRecorded()
    }

    /** The charge started at [startMs] has one line, however often it is recorded; those of other trips are dropped. */
    private fun record(context: Context, stop: ChargeStopEnergy, startMs: Long?, tripId: String?) {
        val id = startMs?.toString().orEmpty()
        val trip = tripId.orEmpty()
        val others = VoltSavedState.string(context, KEY_STOPS).orEmpty().lines()
            .filter { it.isNotBlank() && tripOf(it) == trip }
            .filter { id.isEmpty() || it.split(SEP).getOrNull(STOP_ID) != id }
        val line = listOf(stop.kind.name, stop.storedKwh, stop.durationMin, id, trip).joinToString(SEP)
        VoltSavedState.put(context, KEY_STOPS to (others + line).joinToString("\n"))
    }

    /**
     * Ends [session] with [stop], unless it was closed meanwhile (the car left while the driver was still typing the
     * level): a charge is recorded once.
     */
    fun endOnce(context: Context, session: ChargeSession, stop: ChargeStopEnergy): Boolean {
        if (active(context)?.startMs != session.startMs) return false
        end(context, stop)
        return true
    }

    /** False once another charge is open: what was asked about [session] says nothing of it. */
    internal fun isLast(context: Context, session: ChargeSession): Boolean =
        active(context)?.let { it.startMs == session.startMs } ?: true

    private fun tripOf(line: String) = line.split(SEP).getOrNull(STOP_TRIP).orEmpty()

    /** How many charges were recorded on the trip [tripId]; one outside a trip belongs to none. */
    internal fun stopsOn(context: Context, tripId: String?): Int = if (tripId ==
        null
    ) {
        0
    } else {
        VoltSavedState.string(context, KEY_STOPS).orEmpty().lines().count { tripOf(it) == tripId }
    }

    /** Stops recorded on the last trip with a charge. */
    @JvmStatic
    fun stops(context: Context): List<ChargeStopEnergy> =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_STOPS, null).orEmpty()
            .lines().mapNotNull { line ->
                val f = line.split(SEP)
                runCatching {
                    ChargeStopEnergy(f[1].toDouble(), f[2].toDouble(), ChargerKind.valueOf(f[0]))
                }.getOrNull()
            }

    /** Drops the in-memory copy so the next [active] reloads from storage, as after an app restart. */
    internal fun forgetCacheForTests() {
        cached = null
        powers = mutableListOf()
    }
}
