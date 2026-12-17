package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerSummary
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Adds charging stops to a freshly built car route, and learns real consumption while navigating.
 *
 * Runs once per destination, only when the route starts at the user's position, has no stop yet (the user's
 * own stops are never touched) and a fresh battery reading exists. Stations come from the bundled IRVE pack;
 * their real-time availability is unknown and never presented otherwise.
 */
object VoltRouteCharging {
    private const val TAG = "VoltRouteCharging"

    /** Global factor learned before the garage (Alpha 1 and 2): moved to the active vehicle once (VoltGarage). */
    const val KEY_CORRECTION = "volt_correction_factor"

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Index and its pack date, swapped together so readers never see one without the other. */
    class Stations private constructor(val index: GridStationIndex, val date: String?) {
        /** Makes [VoltRouteCharging] use these stations. Cannot fail: everything was built before. */
        fun install() {
            synchronized(Stations) { stations = this }
        }

        /** Startup load: never overwrites stations an update installed meanwhile. */
        fun installIfNone() {
            synchronized(Stations) { if (stations == null) stations = this }
        }

        companion object {
            fun of(pack: IrvePack.Result) = Stations(GridStationIndex(pack.stations), IrvePack.sourceDate(pack.header))
        }
    }

    @Volatile
    private var stations: Stations? = null

    private val index: GridStationIndex? get() = stations?.index

    /** Number of loaded stations, 0 before the pack is read. */
    val stationCount: Int get() = stations?.index?.size ?: 0

    /** Stations at or near a place, for the place page; null before the pack is read or when there is none. */
    @JvmStatic
    fun chargerSummaryAt(lat: Double, lon: Double): ChargerSummary? = index?.let { ChargerSummary.near(it, lat, lon) }

    /** "Source last modified" date of the loaded IRVE pack, for the licence attribution. */
    val packDate: String? get() = stations?.date

    private var appContext: Context? = null
    private var plannedFor: String? = null

    /** Call once at app start (main thread). */
    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        worker.execute { loadPack(app) }
        RoutingController.get().addRouteBuiltListener { onRouteBuilt() }
        RoutingController.get().addNavigationStateListener { active -> onNavigation(active) }
    }

    private fun loadPack(context: Context) {
        // Downloaded pack if usable and newest, else the one in the APK.
        val loaded = IrvePackStore.load(context)
        if (loaded == null) {
            Log.e(TAG, "No usable station pack")
            return
        }
        Stations.of(loaded.pack).installIfNone()
        Log.i(TAG, "Station pack: ${loaded.name}, ${loaded.pack.stations.size} stations, ${loaded.pack.header}")
    }

    private fun onRouteBuilt() {
        val controller = RoutingController.get()
        if (!controller.isPlanning || !controller.isVehicleRouterType || controller.isFollowingTrack) return
        val points = Framework.nativeGetRoutePoints()
        if (points.size != 2 || !points[0].mIsMyPosition ||
            points.any { it.mPointType == RouteMarkType.Intermediate }
        ) {
            return
        }
        val finish = points.last()
        val key = String.format(Locale.ROOT, "%.5f,%.5f", finish.mLat, finish.mLon)
        if (key == plannedFor) return
        val telemetry = VoltVehicle.snapshot()
        val battery = telemetry.battery?.takeIf { telemetry.usable } ?: return
        val stations = index ?: return
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return
        plannedFor = key
        val simulated = battery.origin == DataOrigin.SIMULATED
        worker.execute {
            val planner = EVRoutePlanner(telemetry.vehicle, VoltVehicle.estimator)
            val plan = planner.plan(corridor.segments, battery.socPercent, corridor.stationsAlong(stations))
            main.post { apply(plan, key, simulated) }
        }
    }

    private fun apply(plan: ChargePlan, key: String, simulated: Boolean) {
        val context = appContext ?: return
        val controller = RoutingController.get()
        val finish = Framework.nativeGetRoutePoints().lastOrNull()
        val sameRoute = finish != null &&
            String.format(Locale.ROOT, "%.5f,%.5f", finish.mLat, finish.mLon) == key
        if (!controller.isPlanning || !sameRoute) return
        val sim = if (simulated) context.getString(R.string.volt_sim_prefix) else ""
        if (!plan.feasible) {
            toast(sim + context.getString(R.string.volt_plan_infeasible))
            return
        }
        if (plan.stops.isEmpty()) return
        val objects = plan.stops.map { stopObject(context, it) }
        // Add all but the last without rebuilding; addStop on the last one triggers a single rebuild.
        var added = 0
        for (obj in objects.dropLast(1)) {
            if (!Framework.nativeCouldAddIntermediatePoint()) break
            if (Framework.nativeAddRoutePoint(
                    obj.title,
                    obj.subtitle,
                    RouteMarkType.Intermediate,
                    false,
                    obj.lat,
                    obj.lon,
                    true,
                )
            ) {
                added++
            }
        }
        controller.addStop(objects.last())
        added++
        val minutes = (plan.chargeTimeS / 60).roundToInt()
        toast(sim + context.getString(R.string.volt_plan_added, added, minutes, plan.arrivalSocPercent.roundToInt()))
    }

    /**
     * Route point for a charging stop: remembered by [VoltChargeOffer] (target, energy for the trip cost), subtitle
     * with the network, power and planned levels.
     */
    fun stopObject(context: Context, stop: ChargeStop): MapObject {
        val s = stop.stationOnRoute.station
        val title = ChargingStopMarks.title(s.name)
        val stored = (stop.departureSocPercent - stop.arrivalSocPercent).coerceAtLeast(0.0) / 100 *
            VoltVehicle.profile.usableCapacityKwh
        val kind = if (s.maxPowerKw > AC_MAX_KW) ChargerKind.DC else ChargerKind.AC
        VoltChargeOffer.remember(
            title,
            s.maxPowerKw,
            stop.departureSocPercent,
            ChargeStopEnergy(stored, stop.chargeTimeS / 60, kind),
        )
        val subtitle = context.getString(
            R.string.volt_stop_subtitle,
            s.network ?: "",
            s.maxPowerKw.roundToInt(),
            stop.arrivalSocPercent.roundToInt(),
            stop.departureSocPercent.roundToInt(),
        )
        return MapObject.createMapObject(MapObject.POI, title, subtitle, s.lat, s.lon)
    }

    /** Loaded stations along [corridor]; empty before the pack is read. */
    fun stationsAlong(corridor: RouteCorridor): List<StationOnRoute> =
        index?.let { corridor.stationsAlong(it) }.orEmpty()

    // Consumption is learned per vehicle by VoltSetup (Smart Range), with or without navigation.
    private fun onNavigation(active: Boolean) {
        if (!active) plannedFor = null
    }

    /** Above this power a station is a fast (DC) one. */
    private const val AC_MAX_KW = 22.0

    private fun toast(text: String) {
        appContext?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
    }
}
