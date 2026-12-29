package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeReplanner

/**
 * The stops the driver accepts to change after a charge ([VoltChargeReplan]), without ever leaving the guidance: they
 * may drive off at once. The present route goes on, on the phone and in the car, until the one through the new stops
 * is ready, and stays when there is none. The chargers accepted are the ones driven to. Main thread.
 */
internal object VoltGuidedStops {
    /** A point taken off the route, and its place among all of them. */
    private class Taken(val at: Int, val point: RouteMarkData)

    /**
     * @param corridor the route [remove] and [add] were found on.
     * @param onChanged once the route goes through the new stops only.
     */
    fun change(
        context: Context,
        remove: List<StationOnRoute>,
        add: List<ChargeStop>,
        corridor: RouteCorridor,
        onChanged: () -> Unit,
    ) {
        val ahead = VoltSpareCharge.pointsAhead()
        val gone = ahead.filter { p -> remove.any { ChargeReplanner.isAt(p.mLat, p.mLon, it) } }
        // The driver's last word: an addition still computed was for the stops they had then.
        VoltStopAdder.cancel()
        when {
            add.isNotEmpty() -> replace(context.applicationContext, ahead, gone, add, corridor, onChanged)
            gone.isNotEmpty() -> takeOff(context.applicationContext, ahead, gone, onChanged)
        }
    }

    /** Takes any [points] still ahead off the route, whoever put them there, in the same way. */
    fun remove(context: Context, points: List<RouteMarkData>, onChanged: () -> Unit) {
        val ahead = VoltSpareCharge.pointsAhead()
        // By index too: a trip may go twice by the same place.
        val gone = ahead.filter { p ->
            points.any { it.mIntermediateIndex == p.mIntermediateIndex && it.mLat == p.mLat && it.mLon == p.mLon }
        }
        VoltStopAdder.cancel()
        if (gone.isEmpty()) return tell(context, changed = false)
        takeOff(context.applicationContext, ahead, gone, onChanged)
    }

    private fun takeOff(app: Context, ahead: List<RouteMarkData>, gone: List<RouteMarkData>, onChanged: () -> Unit) {
        if (gone == ahead.take(gone.size)) return pass(app, gone.size, onChanged)
        val kept = (ahead - gone.toSet()).first()
        build(app, listOf(again(kept)), unlink(gone), onChanged)
    }

    /** The next stops are done with: the guidance goes on from the car to the points after them. */
    private fun pass(app: Context, count: Int, onChanged: () -> Unit) {
        val all = (1..count).all { VoltChargeOffer.passStop() }
        Log.i(TAG, "The next $count stops taken off in guidance: $all")
        if (all) onChanged()
        VoltEnRouteCharge.onOtherRoute(building = true)
        tell(app, all)
    }

    private fun tell(context: Context, changed: Boolean) {
        val (text, notice) = if (changed) {
            R.string.volt_replan_stops_changed to DriverNotice.STOPS_CHANGED
        } else {
            R.string.volt_replan_stops_not_changed to DriverNotice.STOPS_NOT_CHANGED
        }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(notice)
    }

    @Suppress("LongParameterList")
    private fun replace(
        app: Context,
        ahead: List<RouteMarkData>,
        gone: List<RouteMarkData>,
        add: List<ChargeStop>,
        corridor: RouteCorridor,
        onChanged: () -> Unit,
    ) {
        val kept = ahead - gone.toSet()
        val kms = corridor.kmOfStops(ahead.map { it.mLat to it.mLon })
        // How many of the stops kept come before: a new one takes the place of an old one between the same two.
        val free = gone.toMutableList()
        val stops = add.sortedBy { it.stationOnRoute.routeKm }.mapIndexed { i, stop ->
            val before = kms?.let { k -> kept.count { k[ahead.indexOf(it)] <= stop.stationOnRoute.routeKm } }
            val old = free.firstOrNull { g -> before == null || keptBefore(ahead, kept, g) == before }
            old?.let(free::remove)
            val station = stop.stationOnRoute.station
            VoltStopAdder.Stop(station.id, station.lat, station.lon, old, before?.plus(i)) {
                VoltStopObjects.of(app, stop).also {
                    VoltAutoStops.put(it.lat, it.lon, VoltAutoStops.Entry(station.id, stop, 0))
                }
            }
        }
        Log.i(TAG, "In guidance: ${add.size} stops added, ${gone.size} taken off")
        build(app, stops, unlink(free), onChanged)
    }

    /** The route through [stops], the points [taken] being off the list already. */
    private fun build(app: Context, stops: List<VoltStopAdder.Stop>, taken: List<Taken>, onChanged: () -> Unit) {
        Toast.makeText(app, R.string.volt_replan_updating, Toast.LENGTH_LONG).show()
        VoltStopAdder.add(app, stops, changing = true) { failedId, added ->
            when {
                failedId == null -> onChanged()

                // The present route still goes through them.
                added == 0 -> putBack(taken)

                else -> {
                    VoltEnRouteCharge.onStopsChanged(null)
                    VoltTripResume.onTripChanged()
                }
            }
        }
    }

    private fun keptBefore(ahead: List<RouteMarkData>, kept: List<RouteMarkData>, point: RouteMarkData) =
        ahead.takeWhile { it !== point }.count { it in kept }

    /** Asks for the route through the points left as they are: the engine only builds one in guidance for a stop. */
    private fun again(point: RouteMarkData) =
        VoltStopAdder.Stop(point.mTitle.orEmpty(), point.mLat, point.mLon, replaces = point) { objectOf(point) }

    private fun objectOf(p: RouteMarkData) =
        MapObject.createMapObject(MapObject.POI, p.mTitle.orEmpty(), p.mSubtitle.orEmpty(), p.mLat, p.mLon)

    private fun unlink(points: List<RouteMarkData>): List<Taken> {
        val all = Framework.nativeGetRoutePoints()
        val taken = points.map { p ->
            Taken(
                all.indexOfFirst {
                    it.mPointType == p.mPointType && it.mIntermediateIndex == p.mIntermediateIndex
                },
                p,
            )
        }.sortedBy { it.at }
        taken.asReversed().forEach {
            Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, it.point.mIntermediateIndex)
        }
        return taken
    }

    private fun putBack(taken: List<Taken>) = taken.forEach {
        val p = it.point
        val type = RouteMarkType.Intermediate
        val back = Framework.nativeAddRoutePoint(p.mTitle, p.mSubtitle, type, false, p.mLat, p.mLon, false)
        // The core adds a stop last, just before the destination.
        val last = Framework.nativeGetRoutePoints().size - 2
        if (back && it.at < last) Framework.nativeMoveRoutePoint(last, it.at)
    }

    private const val TAG = "VoltReplan"
}
