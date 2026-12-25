package fr.hexoria.volt.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import app.organicmaps.sdk.bookmarks.data.MapObject
import fr.hexoria.volt.ev.ChargeStop

/**
 * Emulator scenario « slow repair », in the debug build only and sent by adb only: the first charger planned after the
 * broadcast is put at sea, so the engine really refuses the route through it, and every planning after that takes
 * [EXTRA_DELAY] ms more. It ends with the process or with `--ez off true`.
 *
 * `adb shell am broadcast -n <app id>/fr.hexoria.volt.app.VoltScenarioReceiver --ei delay 8000 [--ez all true]`;
 * with [EXTRA_ALL] no charger can be reached, and the repair ends without a plan.
 */
class VoltScenarioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        VoltTripPrep.stopObject = VoltStopObjects::of
        VoltTripPrep.beforePlanning = {}
        if (intent.getBooleanExtra(EXTRA_OFF, false)) {
            Log.i(TAG, "scenario off")
            return
        }
        val delayMs = intent.getIntExtra(EXTRA_DELAY, DEFAULT_DELAY_MS).toLong()
        val scenario = SlowRepair(intent.getBooleanExtra(EXTRA_ALL, false), VoltStopObjects::of)
        VoltTripPrep.stopObject = scenario::place
        VoltTripPrep.beforePlanning = {
            if (scenario.started) {
                Log.i(TAG, "planning slowed down by $delayMs ms")
                SystemClock.sleep(delayMs)
            }
        }
        Log.i(TAG, "scenario slow repair: delay $delayMs ms, all=${scenario.all}")
    }

    internal class SlowRepair(val all: Boolean, private val real: (Context, ChargeStop) -> MapObject) {
        @Volatile
        private var atSea: String? = null
        val started get() = atSea != null

        fun place(context: Context, stop: ChargeStop): MapObject {
            val o = real(context, stop)
            val id = stop.stationOnRoute.station.id
            val first = atSea ?: id.also { atSea = it }
            if (!all && id != first) return o
            Log.i(TAG, "charger $id put at sea")
            // Two chargers of one plan never share a place.
            return MapObject.createMapObject(MapObject.POI, o.title, o.subtitle, SEA_LAT, SEA_LON + o.lon / SPREAD)
        }
    }

    internal companion object {
        const val TAG = "VoltScenario"
        const val EXTRA_DELAY = "delay"
        const val EXTRA_ALL = "all"
        const val EXTRA_OFF = "off"
        const val DEFAULT_DELAY_MS = 8_000
        const val SEA_LAT = 47.0
        const val SEA_LON = -8.0
        const val SPREAD = 10
    }
}
