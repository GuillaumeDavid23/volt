package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.nav.MapBox
import fr.hexoria.volt.ev.nav.NavDisplay
import fr.hexoria.volt.ev.nav.RestArea
import fr.hexoria.volt.ev.nav.RestAreaOnRoute
import fr.hexoria.volt.ev.nav.RestAreas
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The next rest area on the driver's side, for the guidance panel ([RestAreas]). Read in the downloaded maps, a stretch
 * at a time and off the main thread. Shown only, never spoken.
 */
object VoltRestAreas {
    const val KEY_ON = "volt_rest_areas"

    /** Read this far ahead, and again when less than half of it is left. */
    private const val STRETCH_KM = 2 * RestAreas.SHOWN_KM + 10

    private val main = Handler(Looper.getMainLooper())

    @VisibleForTesting
    internal var worker: Executor = Executors.newSingleThreadExecutor()

    @VisibleForTesting
    internal var read: (MapBox) -> List<RestArea> = { b ->
        Framework.nativeVoltRestAreas(b.south, b.west, b.north, b.east).mapNotNull(RestArea::parse)
    }

    private var route: RouteCorridor? = null
    private var along: List<RestAreaOnRoute> = emptyList()
    private var readToKm = 0.0
    private var reading = false

    fun isOn(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ON, true)

    /** « Aire de X · 12 km »; null when off, or without any close enough. */
    @MainThread
    fun line(context: Context, corridor: RouteCorridor?, remainingKm: Double?): String? {
        if (corridor == null || remainingKm == null || !isOn(context)) return null
        val travelledKm = (corridor.lengthKm - remainingKm).coerceAtLeast(0.0)
        if (corridor !== route) {
            route = corridor
            along = emptyList()
            readToKm = travelledKm
            reading = false
        }
        if (!reading && readToKm < corridor.lengthKm && readToKm - travelledKm < STRETCH_KM / 2) {
            readOn(corridor, travelledKm)
        }
        return RestAreas.next(along, travelledKm)?.let { (area, km) -> text(context, area, km) }
    }

    private fun readOn(corridor: RouteCorridor, travelledKm: Double) {
        reading = true
        val fromKm = maxOf(readToKm - 1, 0.0)
        val toKm = travelledKm + STRETCH_KM
        worker.execute {
            val found = RestAreas.along(corridor, RestAreas.boxes(corridor, fromKm, toKm).flatMap(read))
            main.post {
                // The route changed meanwhile: what was read is of the old one.
                if (corridor !== route) return@post
                along = (along.filter { it.routeKm > travelledKm } + found).distinct().sortedBy { it.routeKm }
                readToKm = toKm
                reading = false
            }
        }
    }

    @VisibleForTesting
    internal fun text(context: Context, area: RestArea, km: Double): String {
        val kind = context.getString(if (area.services) R.string.volt_rest_services else R.string.volt_rest_area)
        val far = context.getString(R.string.volt_nav_next_km, km.roundToInt().coerceAtLeast(1))
        val name = area.name ?: return listOf(kind, far).joinToString(NavDisplay.SEPARATOR)
        val services = kind.takeIf { area.services }
        return listOfNotNull(name, services, far).joinToString(NavDisplay.SEPARATOR)
    }

    @VisibleForTesting
    internal fun reset() {
        route = null
        along = emptyList()
        reading = false
    }
}
