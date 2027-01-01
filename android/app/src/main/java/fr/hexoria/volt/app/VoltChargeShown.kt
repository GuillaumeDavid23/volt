package fr.hexoria.volt.app

import android.content.Context
import android.os.SystemClock
import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.RoadAhead

/** What the guidance shows of a charge followed without OBD2, on the phone and in the car. Main thread. */
internal object VoltChargeShown {
    private var road: RoadAhead? = null
    private var roadAtMs = 0L

    /** Null without a charge, or when the car may have left the charger: the level is then being asked. */
    fun now(context: Context, nowMs: Long): VoltVehicle.Charging? {
        val session = VoltChargeStore.active(context)
        val leaving = session?.let { VoltLevelQuestions.levelLeavingWith(context, nowMs) }
        if (session == null || leaving == null) {
            roadAtMs = 0L
            return null
        }
        // The road to the next charge is not the arrival; it is then the plan that tells it.
        val arrival = roadAhead(context)?.takeIf { !it.toNextCharge }?.let {
            val soc = leaving.socPercent - it.points
            ArrivalEstimate.of(soc, leaving.socPercent, simulated = false, prudentSoc = soc - it.spreadPoints)
        }
        return VoltVehicle.Charging(session.finish(nowMs, null).level, arrival)
    }

    /** The car is parked: its road is only looked at from time to time, as on the charging screen. */
    private fun roadAhead(context: Context): RoadAhead? {
        val now = SystemClock.elapsedRealtime()
        if (roadAtMs == 0L || now - roadAtMs >= ROAD_MS) {
            roadAtMs = now
            road = VoltRoadAhead.now(context)?.road
        }
        return road
    }

    private const val ROAD_MS = 30_000L
}
