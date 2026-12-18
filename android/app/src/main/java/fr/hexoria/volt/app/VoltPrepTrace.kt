package fr.hexoria.volt.app

import android.os.SystemClock
import android.util.Log
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.trip.PlanCheckResult
import kotlin.math.roundToInt

/** Timings of one trip preparation ([VoltTripPrep]), in the log under [tag], for the performance report. */
internal class VoltPrepTrace(private val tag: String) {
    private var firstBuiltAt = 0L
    private var finalRequestedAt = 0L
    private var builds = 0
    private var finalStops = 0

    fun reset() {
        firstBuiltAt = 0
        builds = 0
    }

    fun routeBuilt() {
        val now = SystemClock.elapsedRealtime()
        builds++
        if (firstBuiltAt == 0L) firstBuiltAt = now
        if (finalRequestedAt != 0L) {
            val what = if (finalStops > 0) "route through chargers" else "route without VoltNav's stops"
            Log.i(tag, "$what built in ${now - finalRequestedAt} ms (build #$builds)")
            finalRequestedAt = 0
        } else {
            Log.i(tag, "route built (build #$builds)")
        }
    }

    fun planned(stationsMs: Long, plan: ChargePlan) {
        Log.i(tag, "stations along: $stationsMs ms; plan: ${plan.stops.size} stops, ${plan.metrics}")
    }

    fun finalRequested(stops: Int) {
        finalRequestedAt = SystemClock.elapsedRealtime()
        finalStops = stops
    }

    fun ready(plan: ChargePlan, check: PlanCheckResult?) {
        val total = SystemClock.elapsedRealtime() - firstBuiltAt
        Log.i(tag, "ready ${total}ms after the first route; ${plan.stops.size} stops; builds $builds")
        check?.legs?.forEachIndexed { i, l ->
            Log.i(
                tag,
                "leg ${i + 1}: ${l.startKm.roundToInt()}-${l.endKm.roundToInt()} km, " +
                    "${"%.1f".format(l.kwh)} kWh, ${l.socStart.roundToInt()} -> ${l.socArrival.roundToInt()} %, " +
                    "charge to ${l.chargeTo?.roundToInt()} % in ${(l.chargeTimeS / 60).roundToInt()} min, " +
                    "${l.stop?.stationOnRoute?.station?.maxPowerKw?.roundToInt()} kW, " +
                    "detour ${l.stop?.stationOnRoute?.detourKm}",
            )
        }
        firstBuiltAt = 0
        builds = 0
    }
}
