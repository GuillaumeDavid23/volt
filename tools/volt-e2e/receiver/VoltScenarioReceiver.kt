package fr.hexoria.volt.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.garage.VehicleCatalog
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Emulator scenarios, in the debug build only and sent by adb only.
 *
 * `--es ask guidance` answers what the guidance says now (JSON in the result of the broadcast); `--es ask route` writes
 * the points of the route in files/[ROUTE_FILE], one « lat lon » per line, for tools/volt-e2e/drive.py to drive along.
 *
 * `--es car <id>` drives this vehicle of the catalogue, `--es car back` the one before it, and `--ei level 62` types
 * the level of its battery; the log says it, to know what came first.
 *
 * Without any of them, « slow repair »: the first charger planned after the
 * broadcast is put at sea, so the engine really refuses the route through it, and every planning after that takes
 * [EXTRA_DELAY] ms more. It ends with the process or with `--ez off true`.
 *
 * `adb shell am broadcast -n <app id>/fr.hexoria.volt.app.VoltScenarioReceiver --ei delay 8000 [--ez all true]`;
 * with [EXTRA_ALL] no charger can be reached, and the repair ends without a plan.
 */
class VoltScenarioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra(EXTRA_ASK)) {
            ASK_GUIDANCE -> return setResultData(guidance(context).toString())
            ASK_ROUTE -> return setResultData(writeRoute(context).toString())
        }
        if (intent.hasExtra(EXTRA_CAR) || intent.hasExtra(EXTRA_LEVEL)) {
            return driveWhenReady(context, intent.getStringExtra(EXTRA_CAR), intent.getIntExtra(EXTRA_LEVEL, -1))
        }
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

    /** No screen lets a driver change anything before the core is there: neither does this, it waits for it. */
    private fun driveWhenReady(context: Context, id: String?, level: Int) {
        val core = MwmApplication.from(context).organicMaps
        if (core.arePlatformAndCoreInitialized()) return setResultData(drive(context, id, level))
        val answer = goAsync()
        val main = Handler(Looper.getMainLooper())
        main.post(object : Runnable {
            override fun run() {
                if (!core.arePlatformAndCoreInitialized()) {
                    main.postDelayed(this, READY_EVERY_MS)
                    return
                }
                answer.resultData = drive(context, id, level)
                answer.finish()
            }
        })
    }

    /** The id of the vehicle now driven, « none » without a vehicle or for one the catalogue does not have. */
    private fun drive(context: Context, id: String?, level: Int): String {
        val back = before
        if (id == CAR_BACK) {
            if (back != null) VoltGarage.update(context) { it.select(back) }
        } else if (id != null) {
            val entry = VoltCatalog.get(context).entries.firstOrNull { it.id == id } ?: return "none"
            before = VoltGarage.selected(context)?.id
            VoltGarage.update(context) { it.put(VehicleCatalog.toVehicle(entry, id)).select(id) }
        }
        if (level >= 0) VoltSetup.enterManual(context, level.toDouble())
        Log.i(TAG, "driver: car ${id ?: "same"}, level ${level.takeIf { it >= 0 } ?: "not typed"}")
        return VoltGarage.selected(context)?.id ?: "none"
    }

    private fun guidance(context: Context): JSONObject {
        val routing = RoutingController.get()
        val state = when {
            routing.isNavigating -> "navigating"
            routing.isPlanning -> "planning"
            else -> "none"
        }
        val info = if (routing.isNavigating) Framework.nativeGetRouteFollowingInfo() else null
        return JSONObject().put("state", state).also { json ->
            info?.let { describe(it, json) }
            info?.let { VoltNavTrip.panel(context, it) }?.let { levels(it, json) }
            if (state != "none") json.put("stops", chargingStops()).put("via", viaAhead())
            VoltChargeStore.active(context)?.let { json.put("charging", it.startMs) }
        }
    }

    /** The charging stops of the route, in its order. */
    private fun chargingStops() = JSONArray(
        Framework.nativeGetRoutePoints().filter { VoltAutoStops.isChargingStop(it) }.map {
            JSONObject().put("lat", it.mLat).put("lon", it.mLon).put("passed", it.mIsPassed)
        },
    )

    /** The stops of any kind still ahead: charges, meals, places of the driver. */
    private fun viaAhead() = Framework.nativeGetRoutePoints()
        .count { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }

    /** The number of points written, 0 without a route. */
    private fun writeRoute(context: Context): Int {
        val points = Framework.nativeGetRouteJunctionPoints(Double.MAX_VALUE).orEmpty()
        File(context.filesDir, ROUTE_FILE).writeText(points.joinToString("") { "${it.mLat} ${it.mLon}\n" })
        return points.size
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
        /** One for the process: a receiver lives for one broadcast only. */
        private var before: String? = null

        const val TAG = "VoltScenario"
        const val EXTRA_ASK = "ask"
        const val ASK_GUIDANCE = "guidance"
        const val ASK_ROUTE = "route"
        const val ROUTE_FILE = "volt_scenario_route.txt"
        const val EXTRA_CAR = "car"
        const val EXTRA_LEVEL = "level"
        const val CAR_BACK = "back"
        const val READY_EVERY_MS = 20L
        const val EXTRA_DELAY = "delay"
        const val EXTRA_ALL = "all"
        const val EXTRA_OFF = "off"
        const val DEFAULT_DELAY_MS = 8_000
        const val SEA_LAT = 47.0
        const val SEA_LON = -8.0
        const val SPREAD = 10

        fun describe(info: RoutingInfo, json: JSONObject): JSONObject = json
            .put("left_m", metres(info.distToTarget))
            .put("left_s", info.totalTimeInSeconds)
            .put("turn_m", metres(info.distToTurn))
            .put("turn", info.carDirection.name)
            .put("street", info.currentStreet)
            .put("next", info.nextStreet)
            .put("limit_mps", info.speedLimitMps)
            .put("lanes", info.lanes?.size ?: 0)
            .put("junction", info.junctionView != null)

        /** The battery levels as the panel writes them: now, at the next charging stop, at the destination. */
        fun levels(panel: VoltNavTrip.Panel, json: JSONObject): JSONObject = json
            .putOpt("now", panel.socNow)
            .putOpt("next", panel.nextCellValue)
            .putOpt("dest", panel.socDest)

        fun metres(d: Distance): Double = when (d.mUnits) {
            Distance.Units.Meters -> d.mDistance
            Distance.Units.Kilometers -> d.mDistance * 1000
            Distance.Units.Feet -> d.mDistance * 0.3048
            Distance.Units.Miles -> d.mDistance * 1609.344
        }
    }
}
