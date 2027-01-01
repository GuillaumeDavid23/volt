package fr.hexoria.volt.app.maps

import android.content.Context
import android.util.Pair
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import fr.hexoria.volt.ev.trip.PointsWithoutMap

/**
 * A route refused because one of its points is in no region of the maps (abroad, at sea): the engine reports it as an
 * internal error, which tells the driver nothing.
 */
object VoltNoMap {
    /** Engine calls, replaced by JVM tests. */
    internal var routePoints: () -> Array<RouteMarkData> = { Framework.nativeGetRoutePoints() }
    internal var regions: (DoubleArray, DoubleArray) -> Array<String> = { lats, lons ->
        MapManager.nativeFindCountries(lats, lons)
    }

    /** A region of the maps, downloaded or not, covers this place. */
    fun covers(lat: Double, lon: Double): Boolean =
        regions(doubleArrayOf(lat), doubleArrayOf(lon)).firstOrNull().orEmpty().isNotEmpty()

    /** Title and message naming the point without a map; null for any other failure. */
    @JvmStatic
    fun message(context: Context, resultCode: Int): Pair<String, String>? {
        if (resultCode != ResultCodes.INTERNAL_ERROR) return null
        val points = routePoints().filter { !it.mIsPassed }
        if (points.isEmpty()) return null
        val found = regions(
            points.map { it.mLat }.toDoubleArray(),
            points.map { it.mLon }.toDoubleArray(),
        )
        val (title, text) = when (PointsWithoutMap.of(found.toList(), points.first().mIsMyPosition)) {
            null -> return null
            PointsWithoutMap.POSITION -> R.string.volt_no_map_position to R.string.volt_no_map_position_text
            PointsWithoutMap.START -> R.string.volt_no_map_start to R.string.volt_no_map_start_text
            PointsWithoutMap.STOP -> R.string.volt_no_map_stop to R.string.volt_no_map_stop_text
            PointsWithoutMap.FINISH -> R.string.volt_no_map_finish to R.string.volt_no_map_finish_text
            PointsWithoutMap.SEVERAL -> R.string.volt_no_map_several to R.string.volt_no_map_several_text
        }
        return Pair(context.getString(title), context.getString(text))
    }
}
