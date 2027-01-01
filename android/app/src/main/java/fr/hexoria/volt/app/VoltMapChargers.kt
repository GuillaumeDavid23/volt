package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargerReports
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.MapChargers
import fr.hexoria.volt.ev.OsmChargersPack
import fr.hexoria.volt.ev.charge.SlowChargers
import fr.hexoria.volt.ev.nearest.ChargerChoice
import java.util.Locale
import java.util.concurrent.Executors

/**
 * The chargers of the map, drawn from the app's data instead of those of OpenStreetMap (docs/volt/MAP_CHARGERS.md):
 * the IRVE pack, then the OpenStreetMap chargers IRVE does not know, both without those reported as not there. The
 * same map is shown on the phone and in the car. Until the pack is read, the chargers of the map stay.
 */
object VoltMapChargers {
    private const val TAG = "VoltMapChargers"
    private const val OSM_ASSET = "volt/osm_chargers.pack"
    private const val REPORTS_ASSET = "volt/charger_reports.tsv"

    /** The slow chargers come back when no faster one is in reach: checked this often while they are hidden. */
    private const val CHECK_MS = 60_000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var osmOnly: List<ChargingStation> = emptyList()

    @Volatile
    private var reported: Set<String> = emptySet()

    private var appContext: Context? = null
    private var coreReady = false

    /** What the map shows now: the same stations and the same choice draw nothing again. Main thread. */
    private var shown: Pair<List<ChargingStation>?, Boolean>? = null
    private var checkedMs = 0L

    /** From Application.onCreate (before the core): reads the assets. */
    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val app = context.applicationContext
        worker.execute { load(app) }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun load(context: Context) {
        try {
            osmOnly = context.assets.open(OSM_ASSET).use { OsmChargersPack.readGzip(it).stations }
        } catch (e: Exception) {
            // The IRVE chargers are drawn all the same.
            Log.w(TAG, "No OpenStreetMap charger pack", e)
        }
        try {
            reported = context.assets.open(REPORTS_ASSET).bufferedReader().use { ChargerReports.parse(it.readText()) }
        } catch (e: Exception) {
            Log.w(TAG, "No list of reported chargers", e)
        }
    }

    /** From VoltAppStart.onCoreReady: the map can take its chargers. Main thread. */
    @JvmStatic
    fun onCoreReady() {
        coreReady = true
        refresh()
    }

    /**
     * Draws the chargers again if the stations or the driver's choice changed. Cheap when nothing did: called after the
     * pack is read, when the garage changes, and every [CHECK_MS] while slow chargers are hidden. Any thread.
     */
    @JvmStatic
    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { refresh() }
            return
        }
        val context = appContext ?: return
        if (!coreReady) return
        val stations = VoltRouteCharging.allStations ?: return
        val car = VoltNearestChargers.car(context)
        val hideSlow = car != null && car.hideSlow && !needsSlow(context, car)
        val wanted = stations to hideSlow
        if (shown?.first === stations && shown?.second == hideSlow) return
        shown = wanted
        worker.execute { draw(context, stations, hideSlow) }
        main.removeCallbacksAndMessages(this)
        if (car?.hideSlow == true) main.postAtTime({ refresh() }, this, SystemClock.uptimeMillis() + CHECK_MS)
    }

    private fun needsSlow(context: Context, car: ChargerChoice.Car): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (checkedMs != 0L && now - checkedMs < CHECK_MS) return shown?.second == false
        checkedMs = now
        val here = MwmApplication.from(context).locationHelper.savedLocation ?: return false
        return ChargerChoice.needsSlow(VoltRouteCharging::stationsNear, here.latitude, here.longitude, car)
    }

    private fun draw(context: Context, stations: List<ChargingStation>, hideSlow: Boolean) {
        val t0 = SystemClock.elapsedRealtime()
        val chargers = MapChargers.shown(stations, osmOnly, reported, hideSlow, SlowChargers::isSlow)
        val n = chargers.size
        val lat = DoubleArray(n)
        val lon = DoubleArray(n)
        val kw = FloatArray(n)
        val toConfirm = BooleanArray(n)
        val titles = Array(n) { "" }
        val subtitles = Array(n) { "" }
        val kind = context.getString(R.string.volt_map_charger)
        val unknown = context.getString(R.string.volt_map_charger_power_unknown)
        val doubt = context.getString(R.string.volt_map_charger_to_confirm)
        chargers.forEachIndexed { i, st ->
            lat[i] = st.lat
            lon[i] = st.lon
            kw[i] = st.maxPowerKw.toFloat()
            toConfirm[i] = st.toConfirm
            titles[i] = st.name.ifBlank { ChargerNames.operator(st.network) ?: kind }
            val power = if (st.maxPowerKw > 0) context.getString(R.string.volt_charger_power_kw, kw(st)) else unknown
            subtitles[i] = listOfNotNull(kind, power, doubt.takeIf { st.toConfirm }).joinToString(" · ")
        }
        main.post {
            val t1 = SystemClock.elapsedRealtime()
            Framework.nativeSetVoltChargers(lat, lon, kw, toConfirm, titles, subtitles)
            val setMs = SystemClock.elapsedRealtime() - t1
            Log.i(TAG, "$n chargers drawn, hideSlow=$hideSlow, built in ${t1 - t0} ms, set in $setMs ms (main thread)")
        }
    }

    private fun kw(st: ChargingStation): String = if (st.maxPowerKw % 1.0 == 0.0) {
        st.maxPowerKw.toInt().toString()
    } else {
        String.format(Locale.getDefault(), "%.1f", st.maxPowerKw)
    }
}
