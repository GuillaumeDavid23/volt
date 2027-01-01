package fr.hexoria.volt.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.app.search.VoltOnlineConsent
import fr.hexoria.volt.app.search.VoltOnlineSearch
import fr.hexoria.volt.app.traffic.TrafficCenter
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.traffic.EventDirection
import fr.hexoria.volt.ev.traffic.GeoPoint
import fr.hexoria.volt.ev.traffic.SpeedObservation
import fr.hexoria.volt.ev.traffic.TrafficLocation
import fr.hexoria.volt.ev.traffic.TrafficSnapshot
import fr.hexoria.volt.ev.traffic.TrafficSource
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Emulator scenarios, in the debug build only and sent by adb only.
 *
 * `--es ask guidance` answers what the guidance says now (JSON in the result of the broadcast); `--es ask route` writes
 * the points of the route in files/[ROUTE_FILE], one « lat lon » per line, for tools/volt-e2e/drive.py to drive along.
 *
 * `--es car <id>` drives this vehicle of the catalogue ([NO_CAR] for none) and `--ei level 62` types the level of its
 * battery: what the screens of the car say of a battery cannot be seen without them (tools/volt-e2e/car.sh).
 *
 * `--es at 49.894,2.296 [--ef kt 30]` puts the car there, in this app only, until `--es at off`
 * ([VoltSimulatedPosition]); `--es at none` is a tunnel, no position at all until the next one.
 *
 * Without any of them, « slow repair »: the first charger planned after the
 * broadcast is put at sea, so the engine really refuses the route through it, and every planning after that takes
 * [EXTRA_DELAY] ms more. It ends with the process or with `--ez off true`.
 *
 * `--es online <url>` switches the online search on towards this service (tools/volt-e2e/online_mock.py), as if the
 * question was answered « Activer » and the service had answered its health check; `--es online off` puts it back off.
 *
 * `--ei jam 2` makes up a station that measures 2 km/h on a kilometre half way of the route followed, with the measured
 * traffic switched on: the other routes of the trip are then worth proposing (tools/volt-e2e/scenarios/reroute.sh).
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
        intent.getStringExtra(EXTRA_ONLINE)?.let { return setResultData(online(context, it)) }
        if (intent.hasExtra(EXTRA_JAM)) return setResultData(jam(context, intent.getIntExtra(EXTRA_JAM, 0)))
        intent.getStringExtra(EXTRA_AT)?.let { at ->
            return setResultData(moveTo(context, at, intent.getFloatExtra(EXTRA_KNOTS, 0f)))
        }
        if (intent.hasExtra(EXTRA_CAR) || intent.hasExtra(EXTRA_LEVEL)) {
            return setResultData(drive(context, intent.getStringExtra(EXTRA_CAR), intent.getIntExtra(EXTRA_LEVEL, -1)))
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

    /** What the position now is, « refused » for what is not a place or when the car already drives by itself. */
    private fun moveTo(context: Context, at: String, knots: Float): String {
        val sdk = MwmApplication.from(context).organicMaps
        val position = position ?: VoltSimulatedPosition(sdk.locationHelper, sdk::arePlatformAndCoreInitialized)
        if (at == AT_OFF) {
            position.off()
            return "real"
        }
        if (at == AT_NONE) return if (position.silence()) "silent" else "real"
        val place = VoltSimulatedPosition.place(at, knots)
        if (place == null || !position.put(place)) return "refused"
        Companion.position = position
        return "simulated"
    }

    /** Where the made-up jam is, « refused » without a route to put it on. */
    private fun jam(context: Context, kmh: Int): String {
        val site = Framework.nativeGetRouteEnergyProfile()?.let(::jamOn) ?: return "refused"
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putBoolean(TrafficCenter.KEY_ENABLED, true)
            putBoolean(TrafficCenter.KEY_MEASURED, true)
        }
        val source = TrafficSource(TAG, TAG, TAG)
        val measure = SpeedObservation(TAG, kmh.toDouble(), null, System.currentTimeMillis(), site.points[0], source)
        TrafficCenter.keepSpeeds(TrafficSnapshot(source, null, null, speeds = listOf(measure)), mapOf(TAG to site))
        return site.points.joinToString(" ") { "${it.lat},${it.lon}" }
    }

    /** The powertrain now driven, « none » without a vehicle. */
    private fun drive(context: Context, id: String?, level: Int): String {
        if (id != null) VoltGarage.update(context) { driving(it, VoltCatalog.get(context), id) }
        if (level in 0..FULL) VoltSetup.enterManual(context, level.toDouble())
        return VoltGarage.selected(context)?.powertrain?.name ?: NO_CAR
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

    private fun online(context: Context, url: String): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (url == "off") {
            VoltOnlineSearch.setEnabled(context, false)
            prefs.edit {
                remove(VoltOnlineSearch.KEY_ENDPOINT)
                remove(VoltOnlineSearch.KEY_READY_AT)
                remove(VoltOnlineSearch.KEY_PROBED_AT)
            }
        } else {
            VoltOnlineSearch.setEndpoint(context, url)
            prefs.edit {
                putBoolean(VoltOnlineConsent.KEY_ASKED, true)
                putLong(VoltOnlineSearch.KEY_READY_AT, System.currentTimeMillis())
                putLong(VoltOnlineSearch.KEY_PROBED_AT, System.currentTimeMillis())
            }
            VoltOnlineSearch.setEnabled(context, true)
        }
        Log.i(TAG, "online search: active=${VoltOnlineSearch.isActive(context)}")
        return """{"active": ${VoltOnlineSearch.isActive(context)}}"""
    }

    internal companion object {
        const val TAG = "VoltScenario"
        const val EXTRA_ASK = "ask"
        const val ASK_GUIDANCE = "guidance"
        const val ASK_ROUTE = "route"
        const val ROUTE_FILE = "volt_scenario_route.txt"
        const val EXTRA_ONLINE = "online"
        const val EXTRA_CAR = "car"
        const val EXTRA_LEVEL = "level"
        const val NO_CAR = "none"
        const val EXTRA_JAM = "jam"
        const val EXTRA_AT = "at"
        const val AT_OFF = "off"
        const val AT_NONE = "none"
        const val EXTRA_KNOTS = "kt"
        const val FULL = 100
        const val EXTRA_DELAY = "delay"
        const val EXTRA_ALL = "all"
        const val EXTRA_OFF = "off"
        const val DEFAULT_DELAY_MS = 8_000
        const val SEA_LAT = 47.0
        const val SEA_LON = -8.0
        const val SPREAD = 10

        /** One for the process: a receiver lives for one broadcast only. */
        private var position: VoltSimulatedPosition? = null

        /** The garage with this vehicle of the catalogue selected; without any selected for another [id]. */
        fun driving(garage: Garage, catalog: VehicleCatalog, id: String): Garage {
            val entry = catalog.entries.firstOrNull { it.id == id } ?: return garage.copy(selectedId = null)
            return garage.put(VehicleCatalog.toVehicle(entry, id)).select(id)
        }

        /** About a kilometre from the middle of the way, in time, of an energy profile. */
        fun jamOn(profile: DoubleArray): TrafficLocation? {
            val points = profile.toList().chunked(PROFILE_FIELDS)
            val from = points.firstOrNull { it[TIME] >= points.last()[TIME] / 2 } ?: return null
            val to = points.firstOrNull { it[DIST] >= from[DIST] + JAM_M } ?: return null
            return TrafficLocation(listOf(from, to).map { GeoPoint(it[0], it[1]) }, null, EventDirection.ALONG)
        }

        private const val PROFILE_FIELDS = 5
        private const val DIST = 2
        private const val TIME = 3
        private const val JAM_M = 1000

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
