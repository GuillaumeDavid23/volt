package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.VisibleForTesting
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.toll.TollClock
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.toll.TollPricer
import fr.hexoria.volt.ev.toll.TollTariffFile
import fr.hexoria.volt.ev.trip.TripOption
import java.util.concurrent.Executors

/**
 * Prices the tolls of the proposed routes from their roads ([TollPricer]) and the grids of the operators, in a file
 * of the phone ([VoltTables]), without any network. Worked out off the main thread, once per route, toll class and
 * departure; until then, and whenever a station has no price, the toll stays « prix inconnu ». Main thread only.
 */
object VoltTolls {
    private const val TAG = "VoltTolls"

    /** Fields per point of [Framework.nativeGetRouteEnergyProfile]: lat, lon, distM, timeS, altM. */
    private const val STRIDE = 5
    private const val DIST = 2
    private const val TIME = 3

    /** Without a planned departure the car leaves now; the tolls that change with the hour are looked at again. */
    private const val NOW_FOR_MS = 15 * 60_000L
    private const val KEPT = 24

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Read on [worker] at the first tolled route; the grids are a file of the app. */
    private var pricer: TollPricer? = null

    private data class Request(val meters: Double, val seconds: Double, val tollClass: TollClass?, val departMs: Long)

    /** Null while it is worked out. */
    private val done = object : LinkedHashMap<Request, TollEstimate?>(KEPT, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Request, TollEstimate?>) = size > KEPT
    }
    private const val LOAD = 0.75f

    /** A proposed route, by its length and time without any stop, and the chargers on the way. */
    private data class Through(val meters: Double, val seconds: Double, val stations: List<String>)

    /**
     * The routes built through their chargers, few and large. The toll can depend on where the car leaves to charge:
     * once known, a card keeps it when the driver looks at another route.
     */
    private val built = object : LinkedHashMap<Through, DoubleArray>(KEPT_BUILT, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Through, DoubleArray>) = size > KEPT_BUILT
    }
    private const val KEPT_BUILT = 6
    private val waiting = LinkedHashMap<Any, () -> Unit>()

    /** Toll of the route on display, tolled in the map; null while it is worked out. */
    fun shown(context: Context, tollClass: TollClass?): TollEstimate? =
        Framework.nativeGetRouteEnergyProfile()?.let { estimate(context, it, tollClass) }

    /** Toll of a proposed route, as [TripOption.tollPrice]: null while it is worked out or when nothing is known. */
    fun of(context: Context, option: TripOption): TollEstimate? {
        if (option.toll !is TollInfo.Tolled) return null
        val direct = VoltRouteAlternatives.profile(option)
        val through = direct?.takeIf { it.size >= STRIDE && option.stops.isNotEmpty() }?.let { p ->
            val last = p.size - STRIDE
            Through(p[last + DIST], p[last + TIME], option.stops.map { it.charge.stationOnRoute.station.id })
        }
        val profile = when {
            // The route really built, charging stops included: leaving the motorway to charge can change the toll.
            option.active && option.checked ->
                Framework.nativeGetRouteEnergyProfile()?.also { if (through != null) built[through] = it }

            else -> through?.let(built::get) ?: direct ?: Framework.nativeGetRouteVariantEnergyProfile(option.variant)
        }
        return profile?.let { estimate(context, it, VoltGarage.selected(context)?.effectiveTollClass()?.value) }
    }

    /** A toll asked by [of] or [shown] is still being worked out. */
    fun isWorking(): Boolean = done.containsValue(null)

    /** Runs the last [action] of [who] once, when the tolls being worked out are ready; nothing when none is. */
    fun whenReady(who: Any, action: () -> Unit) {
        if (done.containsValue(null)) waiting[who] = action
    }

    /** A test that ends before its toll is worked out would leave it « being worked out » for the next one. */
    @VisibleForTesting
    internal fun forgetForTests() {
        done.clear()
        built.clear()
        waiting.clear()
    }

    private fun estimate(context: Context, profile: DoubleArray, tollClass: TollClass?): TollEstimate? {
        if (profile.size < 2 * STRIDE) return null
        val last = profile.size - STRIDE
        val departMs = VoltDeparture.plannedMs ?: (System.currentTimeMillis() / NOW_FOR_MS * NOW_FOR_MS)
        val request = Request(profile[last + DIST], profile[last + TIME], tollClass, departMs)
        if (request in done) return done[request]
        done[request] = null
        val app = context.applicationContext
        worker.execute {
            val toll = runCatching {
                (pricer ?: load(app).also { pricer = it })
                    ?.estimate(points(profile), true, tollClass, departMs) { TollClock.at(departMs, it) }
            }.onFailure { Log.e(TAG, "Tolls not worked out", it) }.getOrNull()
                ?: TollEstimate.Unknown(TollEstimate.NO_TARIFF)
            main.post {
                done[request] = toll
                if (!done.containsValue(null)) waiting.values.toList().also { waiting.clear() }.forEach { it() }
            }
        }
        return null
    }

    private fun points(profile: DoubleArray): List<RoutePoint> = (0 until profile.size / STRIDE).map {
        val o = it * STRIDE
        RoutePoint(profile[o], profile[o + 1], profile[o + DIST], profile[o + TIME])
    }

    private fun load(context: Context): TollPricer? = VoltTables.open(context, DataTable.TOLLS).bufferedReader()
        .use { TollTariffFile.parse(it.readText()) }?.let(::TollPricer)
}
