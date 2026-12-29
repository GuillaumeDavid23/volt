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
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.charge.StationDataStatus
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The charger pack (IRVE) and its index. Planning itself is [VoltTripPrep]. Real-time availability of the stations
 * is unknown and never presented otherwise.
 */
object VoltRouteCharging {
    private const val TAG = "VoltRouteCharging"
    private const val LUXEMBOURG = "volt/chargers_lu.tsv"

    /** Global factor learned before the garage (Alpha 1 and 2): moved to the active vehicle once (VoltGarage). */
    const val KEY_CORRECTION = "volt_correction_factor"

    private val worker = Executors.newSingleThreadExecutor()

    /** Index and its pack date, swapped together so readers never see one without the other. */
    class Stations private constructor(
        val all: List<ChargingStation>,
        val index: GridStationIndex,
        val date: String?,
        val networks: List<String> = emptyList(),
    ) {
        /** Makes [VoltRouteCharging] use these stations. Cannot fail: everything was built before. */
        fun install() {
            synchronized(Stations) { stations = this }
            data.set(StationData.loaded(index.size, date))
            mainHandler.post { VoltMapChargers.refresh() }
        }

        /** Startup load: never overwrites stations an update installed meanwhile. */
        fun installIfNone() {
            val installed = synchronized(Stations) {
                if (stations == null) stations = this
                stations
            }
            installed?.let { data.set(StationData.loaded(it.index.size, it.date)) }
            mainHandler.post { VoltMapChargers.refresh() }
        }

        companion object {
            fun of(pack: IrvePack.Result, abroad: List<ChargingStation> = emptyList()) = Stations(
                pack.stations + abroad,
                GridStationIndex(pack.stations + abroad),
                IrvePack.sourceDate(pack.header),
                fr.hexoria.volt.ev.charge.Networks.ranking(pack.stations),
            )
        }
    }

    @Volatile
    private var stations: Stations? = null

    /**
     * Loading, available, unavailable or failed: what the trip preparation waits for before planning charges
     * ([VoltTripPrep]), and what it explains when the list is missing.
     */
    @JvmField
    val data = StationDataStatus()

    private val index: GridStationIndex? get() = stations?.index

    /** Every loaded station, null before the pack is read; the same list until another pack is installed. */
    val allStations: List<ChargingStation>? get() = stations?.all

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Number of loaded stations, 0 before the pack is read. */
    val stationCount: Int get() = stations?.index?.size ?: 0

    /** Stations at or near a place, for the place page; null before the pack is read or when there is none. */
    @JvmStatic
    fun chargerSummaryAt(lat: Double, lon: Double): ChargerSummary? = index?.let { ChargerSummary.near(it, lat, lon) }

    /** "Source last modified" date of the loaded IRVE pack, for the licence attribution. */
    val packDate: String? get() = stations?.date

    /** Main fast-charging networks of the loaded pack, most chargers first. */
    val networks: List<String> get() = stations?.networks.orEmpty()

    private var appContext: Context? = null

    /** Call once at app start (main thread). */
    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        worker.execute { loadPack(app) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun loadPack(context: Context) {
        try {
            // Downloaded pack if usable and newest, else the one in the APK.
            val loaded = IrvePackStore.load(context)
            if (loaded == null) {
                Log.e(TAG, "No usable station pack")
                data.set(StationData.Unavailable("no usable pack"))
                return
            }
            Stations.of(loaded.pack, abroad(context)).installIfNone()
            Log.i(TAG, "Station pack: ${loaded.name}, ${loaded.pack.stations.size} stations, ${loaded.pack.header}")
        } catch (e: Throwable) {
            // Low memory, unreadable asset: whatever happens, the trip preparation must know and say it.
            Log.e(TAG, "Station pack not loaded", e)
            data.set(StationData.Error(e.message ?: e.javaClass.simpleName))
        }
    }

    /** Chargers of the neighbouring countries, from their own files; without them the French ones still serve. */
    fun abroad(context: Context): List<ChargingStation> =
        runCatching { context.assets.open(LUXEMBOURG).use { IrvePack.read(it, IrvePack.CHARGY).stations } }
            .onFailure { Log.w(TAG, "No stations of Luxembourg", it) }
            .getOrDefault(emptyList())

    /** « Réessayer » after a failed or missing pack: reads it again (the preparation then plans by itself). */
    @JvmStatic
    fun retry() {
        val app = appContext ?: return
        if (data.retry()) worker.execute { loadPack(app) }
    }

    /** Loaded stations within [radiusKm] of a point; empty before the pack is read. */
    fun stationsNear(lat: Double, lon: Double, radiusKm: Double): List<ChargingStation> =
        index?.stationsNear(lat, lon, radiusKm).orEmpty()

    /** Loaded stations along [corridor]; empty before the pack is read. */
    fun stationsAlong(corridor: RouteCorridor): List<StationOnRoute> =
        index?.let { corridor.stationsAlong(it) }.orEmpty()
}
