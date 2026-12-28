package fr.hexoria.volt.app.search

import android.content.Context
import android.os.SystemClock
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.search.SearchResult
import fr.hexoria.volt.app.VoltNearestChargers
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.ev.charge.SlowChargers
import fr.hexoria.volt.ev.nearest.ChargerChoice

/**
 * The search list without the chargers the driver hides ([SlowChargers]). Its chargers are the map's, whose power is
 * mostly unknown: the charger catalogue gives it, and one it does not know stays. Main thread.
 */
object VoltSlowChargers {
    private var checkedMs = 0L
    private var needed = false

    @JvmStatic
    fun visible(context: Context?, results: Array<SearchResult>): Array<SearchResult> {
        val car = context?.let(VoltNearestChargers::car)?.takeIf { it.hideSlow } ?: return results
        val chargers = results.filter { VoltSearchResultRow.isCharger(context, it.description?.localizedFeatureType) }
        val slow = chargers.filter { SlowChargers.isSlowPlace(VoltRouteCharging::stationsNear, it.lat, it.lon) }
        // No other charger in this list: hiding them would only say « nothing found ».
        if (slow.isEmpty() || slow.size == chargers.size || needsSlow(context, car)) return results
        return results.filterNot { r -> slow.any { it === r } }.toTypedArray()
    }

    /** Why a slow charger is in the list although they are hidden: no faster one within reach. Null otherwise. */
    fun note(context: Context, result: SearchResult): String? {
        val car = VoltNearestChargers.car(context)?.takeIf { it.hideSlow } ?: return null
        val slow = VoltSearchResultRow.isCharger(context, result.description?.localizedFeatureType) &&
            SlowChargers.isSlowPlace(VoltRouteCharging::stationsNear, result.lat, result.lon)
        return if (slow && needsSlow(context, car)) context.getString(R.string.volt_slow_back) else null
    }

    /** Asked at each batch of results, worked out at most every [CHECK_MS]. */
    private fun needsSlow(context: Context, car: ChargerChoice.Car): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (checkedMs == 0L || now - checkedMs > CHECK_MS) {
            val here = MwmApplication.from(context).locationHelper.savedLocation
            needed = here != null &&
                ChargerChoice.needsSlow(VoltRouteCharging::stationsNear, here.latitude, here.longitude, car)
            checkedMs = now
        }
        return needed
    }

    internal fun forgetForTests() {
        checkedMs = 0L
    }

    private const val CHECK_MS = 10_000L
}
