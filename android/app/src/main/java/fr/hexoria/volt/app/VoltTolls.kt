package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.toll.TollEngine
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.toll.TollMatcher
import fr.hexoria.volt.ev.toll.TollTariffFile
import fr.hexoria.volt.ev.toll.TollTariffTable
import java.util.concurrent.Executors

/**
 * Prices the tolls of the route on display (A3-6): the toll booths the map shows on the route, matched to the
 * APRR and AREA grids. Worked out off the main thread, once per route and toll class; until then, and whenever a
 * booth is not recognised, the cost line keeps « péage, prix inconnu ».
 */
object VoltTolls {
    private const val TAG = "VoltTolls"
    private const val STRIDE = 5

    private val worker = Executors.newSingleThreadExecutor()

    @Volatile
    private var tables: List<TollTariffTable>? = null

    private data class Request(val route: Pair<Double, Double>, val tollClass: TollClass?, val plannedMs: Long?)

    @Volatile
    private var asked: Request? = null

    @Volatile
    private var done: Pair<Request, TollEstimate>? = null

    /** Toll of the route identified by [route] (length, time), or null while it is worked out. Main thread. */
    fun estimate(context: Context, route: Pair<Double, Double>, tollClass: TollClass?): TollEstimate? {
        val request = Request(route, tollClass, VoltDeparture.plannedMs)
        done?.takeIf { it.first == request }?.let { return it.second }
        if (asked == request) return null
        val flat = Framework.nativeGetRouteEnergyProfile() ?: return null
        asked = request
        val latLon = DoubleArray(flat.size / STRIDE * 2) { i -> flat[(i / 2) * STRIDE + i % 2] }
        val app = context.applicationContext
        worker.execute {
            runCatching {
                val loaded = tables ?: load(app).also { tables = it }
                val booths = Framework.nativeGetTollBoothsAlong(latLon).toList()
                val match = TollMatcher.match(booths, loaded)
                Log.i(TAG, "booths $booths -> ${match.passages}, unmatched ${match.unmatched}")
                done =
                    request to
                    TollEngine(loaded).estimate(
                        true,
                        match,
                        tollClass,
                        request.plannedMs ?: System.currentTimeMillis(),
                    )
            }.onFailure {
                Log.e(TAG, "Tolls not worked out", it)
                asked = null
            }
        }
        return null
    }

    private fun load(context: Context): List<TollTariffTable> = runCatching {
        VoltTables.open(context, DataTable.TOLLS).bufferedReader().use {
            TollTariffFile.parse(it.readText())
        }
    }.onFailure { Log.e(TAG, "Toll tariffs unreadable", it) }.getOrDefault(emptyList())
}
