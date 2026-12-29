package fr.hexoria.volt.app

import android.app.Activity
import android.app.Dialog
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeReplanner
import fr.hexoria.volt.ev.charge.Replan
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * After a charge, once the driver confirmed the level (typed, or preset from an OBD2 measure): re-plans the rest of the
 * route (A3-4). The car is stopped, so a dialog is fine. The driver's route is kept unless they accept a change.
 * In guidance the present route goes on until the new one is ready ([VoltGuidedStops]).
 */
object VoltChargeReplan {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Replaced by JVM tests. */
    @VisibleForTesting
    internal var stationsAlong: (RouteCorridor) -> List<StationOnRoute> = VoltRouteCharging::stationsAlong

    /** Planned charging stops still ahead, as found on the route. */
    private class Context(
        val trip: Trip,
        val planned: List<StationOnRoute>,
        val wayBackPercent: Double?,
        val corridor: RouteCorridor,
    )

    /** What an answer is about: the vehicle and the points of the route, in their order. */
    private data class Trip(val vehicleId: String?, val points: List<Triple<RouteMarkType, Double, Double>>)

    private fun tripNow(activity: Activity) = Trip(
        VoltGarage.selected(activity)?.id,
        VoltTripResume.routePoints().filter { it.mPointType != RouteMarkType.Start }
            .map { Triple(it.mPointType, it.mLat, it.mLon) },
    )

    /** A check not answered yet: a turned screen shows it again ([resume]). Main thread. */
    private class Pending(val soc: Int, val trip: Trip, val corridor: RouteCorridor) {
        var result: Replan? = null
        var planned: List<StationOnRoute> = emptyList()
        var wayBackPercent: Double? = null
        var screen: Screen? = null
    }

    /** Where the answer is shown, and what follows it there. */
    private class Screen(val activity: ComponentActivity, val onDone: () -> Unit, val onChargeMore: () -> Unit) {
        var dialog: Dialog? = null
    }

    private var pending: Pending? = null

    /** The charging screen is back after a rotation or a change of theme: it gets the check under way, if any. */
    fun resume(activity: ComponentActivity, onDone: () -> Unit, onChargeMore: () -> Unit) {
        pending?.let { attach(it, Screen(activity, onDone, onChargeMore)) }
    }

    private fun attach(check: Pending, screen: Screen) {
        check.screen = screen
        screen.activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    screen.dialog?.dismiss()
                    if (check.screen === screen) check.screen = null
                    // Left for good, not turned: nobody waits for the answer any more.
                    if (screen.activity.isFinishing && pending === check) pending = null
                }
            },
        )
        deliver(check)
    }

    private fun deliver(check: Pending) {
        val screen = check.screen ?: return
        val result = check.result ?: return
        if (screen.activity.isFinishing || screen.activity.isDestroyed) return
        // Once: the next screen must not ask again what was answered.
        fun answered(then: () -> Unit) = {
            if (pending === check) pending = null
            then()
        }
        // Another trip, other stops or another vehicle meanwhile: the answer is not about this one.
        if (tripNow(screen.activity) != check.trip) return answered(screen.onDone)()
        val context = Context(check.trip, check.planned, check.wayBackPercent, check.corridor)
        screen.dialog =
            show(screen.activity, check.soc, result, context, answered(screen.onDone), answered(screen.onChargeMore))
    }

    /**
     * Checks the rest of the trip with [socPercent]. [onDone] runs when there is nothing to check or once the driver
     * answered; [onChargeMore] when they choose to keep charging.
     */
    fun check(activity: ComponentActivity, socPercent: Double, onDone: () -> Unit, onChargeMore: () -> Unit) {
        val controller = RoutingController.get()
        val onRoute = (controller.isNavigating || controller.isPlanning) && controller.isVehicleRouterType
        val corridor = Framework.nativeGetRouteEnergyProfile()?.takeIf { onRoute }?.let { RouteCorridor.fromFlat(it) }
        if (corridor == null) {
            onDone()
            return
        }
        val travelledKm = (Framework.nativeGetRouteDistanceFromBeginM() / M_PER_KM).coerceAtLeast(0.0)
        val charges = Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
            .filter { VoltAutoStops.isChargingStop(it) }
        val meals = charges.mapNotNull { p ->
            VoltAutoStops.chargeEntry(p)?.let { e -> e.stop?.meal?.let { meal -> e.stationId?.to(meal) } }
        }.toMap()
        val stops = charges.map {
            ChargeReplanner.RouteStop(it.mLat, it.mLon, VoltAutoStops.chargeEntry(it)?.stationId)
        }
        val profile = VoltVehicle.planningProfile()
        val estimator = estimator(controller.isNavigating)
        val prefs = VoltChargeTariffs.plannerPrefs(activity)
        val wished = VoltDestinationCharge.onRoute(prefs)
        val usual = VoltDestinationCharge.whileDriving(prefs)
        val excluded = VoltDriverChoices.choices.excluded.toSet()
        val wayBack = VoltDestinationCharge.wayBackPercent(activity, corridor, socPercent)
        val check = Pending(socPercent.roundToInt(), tripNow(activity), corridor)
        check.wayBackPercent = wayBack
        pending = check
        attach(check, Screen(activity, onDone, onChargeMore))
        worker.execute {
            val stations = VoltChargeAvailability.mark(stationsAlong(corridor))
            val planned = ChargeReplanner.matching(stations, stops)
            val trip = ChargeReplanner.Trip(
                corridor.segments,
                travelledKm,
                socPercent,
                stations,
                planned,
                excluded,
                wished,
                usual,
                wayBack,
                meals,
            )
            val result = told(trip, checked(ChargeReplanner(EVRoutePlanner(profile, estimator)), trip))
            // The route stays as it is until the driver says otherwise: its levels are those of the new start.
            val kept = if (result is Replan.OnTrack) {
                ChargeReplanner.Kept(result.stops, result.arrivalSocPercent)
            } else {
                ChargeReplanner.kept(trip, profile, estimator)
            }
            main.post {
                if (pending !== check) return@post
                if (tripNow(activity) == check.trip) follow(kept.stops, kept.arrivalSocPercent)
                check.planned = planned
                check.result = result
                deliver(check)
            }
        }
    }

    /** In guidance, the car was driving or charging: its cabin is not warmed again, and it leaves now. */
    private fun estimator(guided: Boolean) =
        VoltVehicle.planningEstimator().let { if (guided) it.goingOnAt(System.currentTimeMillis()) else it }

    /** In the log, to compare with what the guidance says once the stops are on the route ([VoltEnRouteCharge]). */
    private fun told(trip: ChargeReplanner.Trip, result: Replan): Replan {
        val stops = when (result) {
            is Replan.OnTrack -> result.stops
            is Replan.FewerStops -> result.kept
            is Replan.NewStops -> result.plan.stops
            is Replan.Infeasible -> emptyList()
        }
        val levels = stops.joinToString {
            "${it.arrivalSocPercent} to ${it.departureSocPercent} % at ${it.stationOnRoute.routeKm} km"
        }
        Log.i(
            TAG,
            "From ${trip.socPercent} % at ${trip.travelledKm} km: $levels, ${result.arrivalSocPercent} % at the end",
        )
        return result
    }

    /** The panel and the charging screen go on with [stops] and [arrivalPercent]. */
    private fun follow(stops: List<ChargeStop>, arrivalPercent: Double) {
        val marks = Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
        for (stop in stops) {
            marks.firstOrNull { ChargeReplanner.isAt(it.mLat, it.mLon, stop.stationOnRoute) }
                ?.let { VoltAutoStops.afterCharge(it, stop) }
        }
        VoltEnRouteCharge.afterCharge(arrivalPercent)
    }

    /** Worker: the new stops with the router's answer on how to reach them, chosen again when one cannot be. */
    private fun checked(replanner: ChargeReplanner, first: ChargeReplanner.Trip): Replan {
        var trip = first
        var result = replanner.replan(trip)
        repeat(MAX_ACCESS_CHECKS) {
            val unknown = (result as? Replan.NewStops)?.plan?.stops?.map { it.stationOnRoute }.orEmpty()
                .filter { it.nearFastRoad && it.access == AccessCheck.NOT_ASKED }
            val ticket = VoltStationAccess.askFromWorker(unknown) ?: return result
            trip = trip.copy(stations = VoltStationAccess.applied(trip.stations, ticket, "after charge"))
            result = replanner.replan(trip)
        }
        return result
    }

    @Suppress("LongParameterList")
    private fun show(
        activity: Activity,
        soc: Int,
        result: Replan,
        context: Context,
        onDone: () -> Unit,
        onChargeMore: () -> Unit,
    ): Dialog {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.volt_replan_title)
            .setOnCancelListener { onDone() }
        val arrival = result.arrivalSocPercent?.roundToInt()
        when (result) {
            is Replan.OnTrack -> {
                // New targets for the stops ahead: the charging screen and the trip cost use them.
                result.stops.forEach { VoltStopObjects.of(activity, it) }
                val text = onTrack(activity, soc, result)
                dialog.setMessage(withWayBack(activity, text, result.forWayBack, result, context))
                    .setPositiveButton(R.string.volt_replan_ok) { _, _ -> onDone() }
            }

            is Replan.FewerStops -> {
                val skipped = result.skipped.joinToString(", ") { name(activity, it) }
                val text = activity.getString(R.string.volt_replan_fewer, soc, skipped, arrival)
                dialog.setMessage(withWayBack(activity, text, result.forWayBack, result, context))
                    .setPositiveButton(R.string.volt_replan_remove) { _, _ ->
                        change(activity, context, result.skipped, emptyList()) {
                            follow(result.kept, result.arrivalSocPercent)
                        }
                        onDone()
                    }
                    .setNegativeButton(R.string.volt_replan_keep) { _, _ ->
                        VoltSpareCharge.keep(result.skipped.map { it.station.id })
                        onDone()
                    }
            }

            is Replan.NewStops -> {
                val plannedIds = context.planned.map { it.station.id }.toSet()
                val added = result.plan.stops.filter { it.stationOnRoute.station.id !in plannedIds }
                val stops = result.plan.stops.joinToString(", ") { name(activity, it.stationOnRoute) }
                val text = activity.getString(R.string.volt_replan_new, soc, stops, arrival)
                val message = withWayBack(activity, text, false, result, context)
                dialog.setMessage(message).setPositiveButton(R.string.volt_replan_update) { _, _ ->
                    change(activity, context, result.replaced, added) {
                        follow(result.plan.stops, result.arrivalSocPercent)
                    }
                    onDone()
                }.setNegativeButton(R.string.volt_replan_keep) { _, _ -> onDone() }
            }

            is Replan.Infeasible ->
                dialog
                    .setMessage(activity.getString(R.string.volt_replan_infeasible, soc))
                    .setPositiveButton(R.string.volt_replan_charge_more) { _, _ -> onChargeMore() }
                    .setNegativeButton(R.string.volt_replan_close) { _, _ -> onDone() }
        }
        return dialog.show()
    }

    private fun onTrack(activity: Activity, soc: Int, result: Replan.OnTrack): String {
        val arrival = result.arrivalSocPercent.roundToInt()
        val next = result.stops.firstOrNull() ?: return activity.getString(R.string.volt_replan_direct, soc, arrival)
        return activity.getString(
            R.string.volt_replan_next,
            soc,
            name(activity, next.stationOnRoute),
            next.arrivalSocPercent.roundToInt(),
            next.departureSocPercent.roundToInt(),
            arrival,
        )
    }

    /** [text], then a reserve not kept, why a stop is kept for the way back, or a charge to expect on the way back. */
    private fun withWayBack(
        activity: Activity,
        text: String,
        kept: Boolean,
        result: Replan,
        context: Context,
    ): String {
        val short = context.wayBackPercent?.let { (result.arrivalSocPercent ?: 0.0) < it - ROUNDING_POINTS } == true
        val under = result.underReservePercent?.let {
            val arrival = (result.arrivalSocPercent ?: 0.0).roundToInt()
            activity.getString(R.string.volt_topup_title_below, arrival, it.roundToInt())
        }
        return listOfNotNull(
            text,
            under,
            activity.getString(R.string.volt_replan_way_back_kept).takeIf { kept },
            activity.getString(R.string.volt_replan_way_back_short).takeIf { short },
        ).joinToString("\n\n")
    }

    private fun name(activity: Activity, s: StationOnRoute): String =
        ChargerNames.readable(s.station) ?: activity.getString(R.string.volt_charger_generic_name)

    /** Takes [remove] off the route and adds [add]; [follow] gives the levels then on the route. */
    private fun change(
        activity: Activity,
        context: Context,
        remove: List<StationOnRoute>,
        add: List<ChargeStop>,
        follow: () -> Unit,
    ) {
        if (tripNow(activity) != context.trip) return
        if (RoutingController.get().isNavigating) {
            VoltGuidedStops.change(activity, remove, add, context.corridor) {
                follow()
                VoltEnRouteCharge.onStopsChanged(VoltEnRouteCharge.plannedArrivalPercent)
                VoltTripResume.onTripChanged()
            }
            return
        }
        follow()
        if (!apply(remove, add.map { it to VoltStopObjects.of(activity, it) }, context.corridor)) return
        Toast.makeText(activity, R.string.volt_replan_applied, Toast.LENGTH_LONG).show()
    }

    /**
     * Outside guidance: the new stops go where [corridor], the route they were found on, passes them. False when
     * nothing changes.
     */
    @VisibleForTesting
    internal fun apply(
        remove: List<StationOnRoute>,
        add: List<Pair<ChargeStop, MapObject>>,
        corridor: RouteCorridor,
    ): Boolean {
        val controller = RoutingController.get()
        val indexes = Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
            .filter { p -> remove.any { ChargeReplanner.isAt(p.mLat, p.mLon, it) } }
            .map { it.mIntermediateIndex }
            .sortedDescending()
        if (indexes.isEmpty() && add.isEmpty()) return false
        add.forEach { (stop, obj) ->
            VoltAutoStops.put(obj.lat, obj.lon, VoltAutoStops.Entry(stop.stationOnRoute.station.id, stop, 0))
        }
        if (add.isEmpty()) {
            indexes.dropLast(1).forEach { Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, it) }
            controller.removeStop(RouteMarkType.Intermediate, indexes.last())
        } else {
            indexes.forEach { Framework.nativeRemoveRoutePoint(RouteMarkType.Intermediate, it) }
            VoltStopOrder.addCharges(add, corridor)
            controller.checkAndBuildRoute()
        }
        return true
    }

    private const val TAG = "VoltReplan"
    private const val M_PER_KM = 1000.0
    private const val MAX_ACCESS_CHECKS = 3
    private const val ROUNDING_POINTS = 1.0
}
