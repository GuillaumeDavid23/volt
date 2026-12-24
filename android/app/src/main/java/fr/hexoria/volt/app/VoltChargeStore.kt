package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.ChargingCar
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.OpenSession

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
        val raw = PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null) ?: return null
        val f = raw.split(SEP)
        val session = runCatching {
            val history = f.drop(FIXED_FIELDS).map { it.split('@').let { (t, kw) -> t.toLong() to kw.toDouble() } }
            ChargeSession(
                car(),
                ChargerKind.valueOf(f[0]),
                history.first().second,
                ChargeStart(f[1].toDouble(), f[2].toDouble(), f[3].toLong()),
                f[4].toDouble(),
            ).also { s ->
                history.drop(1).forEach { (t, kw) -> s.changeStationPower(kw, t) }
                powers = history.toMutableList()
            }
        }.getOrNull()
        cached = session
        return session
    }

    /** The open session by the trip it belongs to, null when none is open. */
    @JvmStatic
    fun openSession(context: Context): OpenSession? {
        active(context) ?: return null
        return OpenSession(PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_TRIP, null))
    }

    @JvmStatic
    fun start(context: Context, session: ChargeSession) {
        cached = session
        powers = mutableListOf(session.startMs to session.stationKw)
        val tripId = VoltTripResume.liveTripId()
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            if (tripId != null) putString(KEY_TRIP, tripId) else remove(KEY_TRIP)
        }
        save(context, session)
        VoltTripResume.onCharging(started = true, tripId)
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

    private fun save(context: Context, s: ChargeSession) {
        val fixed = listOf(s.kind.name, s.startSoc, s.start.uncertaintyPoints, s.startMs, s.targetSoc)
        val raw = (fixed + powers.map { (t, kw) -> "$t@$kw" }).joinToString(SEP)
        PreferenceManager.getDefaultSharedPreferences(context).edit { putString(KEY, raw) }
    }

    @JvmStatic
    fun end(context: Context, stop: ChargeStopEnergy?) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val tripId = prefs.getString(KEY_TRIP, null)
        cached = null
        VoltTripResume.onCharging(started = false, tripId)
        if (stop != null) VoltChargeOffer.onChargeRecorded()
        prefs.edit {
            remove(KEY)
            remove(KEY_TRIP)
            if (stop != null) {
                val line = "${stop.kind.name}$SEP${stop.storedKwh}$SEP${stop.durationMin}"
                putString(KEY_STOPS, listOfNotNull(prefs.getString(KEY_STOPS, null), line).joinToString("\n"))
            }
        }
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

    /** Stops recorded since [clearStops] (the trip cost reads them). */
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

    @JvmStatic
    fun clearStops(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).edit { remove(KEY_STOPS) }
}
