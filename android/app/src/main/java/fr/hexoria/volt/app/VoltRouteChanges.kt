package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.routing.AvoidCrossing
import fr.hexoria.volt.ev.routing.RouteChange
import fr.hexoria.volt.ev.routing.RouteDelta
import fr.hexoria.volt.ev.routing.RouteSnapshot
import fr.hexoria.volt.ev.routing.RouteStop
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * After the driver adds stops to a planned route, shows how the route changed when the change is large and lets them
 * take the stops back. VoltNav's own charging stops are not asked about: the trip panel shows them, and taking one off
 * here would only have it planned again. The engine already keeps the chosen route as
 * much as it can (stop placed where that route passes); this is the check the driver sees.
 */
object VoltRouteChanges {
    private var last: RouteSnapshot? = null
    private var appContext: Context? = null
    private var sizeNoticeFinish: RouteStop? = null
    private var avoidNoticeFinish: RouteStop? = null

    /** Call once at app start (main thread). */
    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        RoutingController.get().addRouteBuiltListener { onRouteBuilt() }
    }

    private fun onRouteBuilt() {
        val controller = RoutingController.get()
        // Behind the experimental engine switch, like the stop placement it reports on.
        val planningCarRoute = controller.isPlanning && controller.isVehicleRouterType && !controller.isFollowingTrack
        if (planningCarRoute) noticeAvoidCrossing()
        if (!VoltAvoidAreas.isEngineOn() || !planningCarRoute) {
            last = null
            return
        }
        val current = snapshot() ?: return
        val before = last
        last = current
        noticeVehicleSize(current)
        if (before == null) return
        val added = RouteChange.addedStops(before.stops, current.stops) ?: return
        val own = VoltAutoStops.onRoute()
        val byDriver = added.map { current.stops[it] }.filterNot { s -> own.any { s.sameAs(it.asStop()) } }
        if (byDriver.isEmpty()) return
        val delta = RouteChange.delta(before, current)
        if (RouteChange.isImportant(before, delta)) show(delta, byDriver)
    }

    /**
     * The router crosses a strict avoid zone only when no other route exists (start, finish or a stop inside, or the
     * zone cuts every road): told once per destination, never left silent.
     */
    private fun noticeAvoidCrossing() {
        val app = appContext ?: return
        val zones = VoltAvoidAreas.list().takeIf { it.isNotEmpty() } ?: return
        val last = Framework.nativeGetRoutePoints().lastOrNull() ?: return
        val finish = RouteStop(last.mLat, last.mLon, intermediate = false)
        if (avoidNoticeFinish?.sameAs(finish) == true) return
        val flat = Framework.nativeGetRouteEnergyProfile() ?: return
        val n = flat.size / PROFILE_STRIDE
        val lats = DoubleArray(n) { flat[it * PROFILE_STRIDE] }
        val lons = DoubleArray(n) { flat[it * PROFILE_STRIDE + 1] }
        val crossed = AvoidCrossing.strictKm(lats, lons, zones, System.currentTimeMillis())
        avoidNoticeFinish = finish
        if (crossed.isEmpty()) return
        val activity = MwmApplication.from(app).topActivity ?: return
        val text = crossed.joinToString("\n") { (zone, km) ->
            activity.getString(R.string.volt_avoid_crossed, zone.name, String.format(Locale.getDefault(), "%.1f", km))
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_avoid_crossed_title)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    /** Values per point of [Framework.nativeGetRouteEnergyProfile]: lat, lon, then distance, time and altitude. */
    private const val PROFILE_STRIDE = 5

    /** Experimental vehicle size: one notice per new destination, only when the driver entered a size. */
    private fun noticeVehicleSize(current: RouteSnapshot) {
        val context = appContext ?: return
        val finish = current.stops.lastOrNull() ?: return
        if (sizeNoticeFinish?.sameAs(finish) == true) return
        val size = VoltVehicleSize.load(context)
        if (!size.isSet) return
        sizeNoticeFinish = finish
        VoltVehicleSize.showRouteNotice(context, size)
    }

    private fun snapshot(): RouteSnapshot? {
        val summary = Framework.nativeGetRouteSummary() ?: return null
        val stops = Framework.nativeGetRoutePoints().map { it.asStop() }
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
        // Energy is told in kWh: nothing to say for a vehicle that burns fuel.
        val electric = appContext?.let { VoltGarage.selected(it) }?.powertrain?.burnsFuel != true
        val kwh = corridor?.takeIf { electric }?.let { VoltVehicle.planningEstimator().routeKwh(it.segments) }
        return RouteSnapshot(stops, summary[0], summary[1], summary[2], kwh)
    }

    private fun RouteMarkData.asStop() = RouteStop(mLat, mLon, intermediate = mPointType == RouteMarkType.Intermediate)

    private fun show(delta: RouteDelta, added: List<RouteStop>) {
        val app = appContext ?: return
        val activity = MwmApplication.from(app).topActivity ?: return
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_route_change_title)
            .setMessage(describe(activity, delta))
            .setPositiveButton(R.string.volt_route_change_keep, null)
            .setNegativeButton(activity.resources.getQuantityString(R.plurals.volt_route_change_undo, added.size)) {
                    _,
                    _,
                ->
                undo(added)
            }
            .show()
    }

    /** Removes the added stops still on the route, wherever they are in it now, then rebuilds once. */
    internal fun undo(added: List<RouteStop>) {
        if (!RoutingController.get().isPlanning) return
        val indices = Framework.nativeGetRoutePoints().filter { p -> added.any { it.sameAs(p.asStop()) } }
            .map { it.mIntermediateIndex }.sortedDescending()
        if (indices.isEmpty()) return
        for (index in indices.dropLast(1)) Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, index)
        RoutingController.get().removeStop(RouteMarkType.Intermediate, indices.last())
    }

    internal fun describe(context: Context, delta: RouteDelta): String {
        val minutes = (delta.timeS / 60).roundToInt()
        val km = delta.distanceM / 1000
        val lines = mutableListOf(
            context.getString(R.string.volt_route_change_time, signed(minutes.toDouble(), 0)),
            context.getString(R.string.volt_route_change_distance, signed(km, 1)),
            context.getString(R.string.volt_route_change_toll, signed(delta.tollM / 1000, 1)),
        )
        delta.energyKwh?.let { lines += context.getString(R.string.volt_route_change_energy, signed(it, 1)) }
        return lines.joinToString("\n")
    }

    private fun signed(value: Double, decimals: Int): String {
        val text = String.format(Locale.getDefault(), "%.${decimals}f", abs(value))
        return (if (value < 0) "−" else "+") + text
    }
}
