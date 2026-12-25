package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot

/**
 * The driver accepted other stops while being guided: the route is built and prepared again in the preview, then the
 * guidance they never asked to leave goes on. Only on the very stops they accepted and a plan that holds: a failed
 * route, a level to give, an unreachable trip or other chargers leave the preview, for them to look at. Main thread.
 */
internal object VoltGuidanceReturn {
    private const val TAG = "VoltReplan"
    private val main = Handler(Looper.getMainLooper())

    /** The points accepted, null when nothing waits. Their order is left to the router. */
    private var waited: Set<Triple<RouteMarkType, Double, Double>>? = null
    private var appContext: Context? = null
    private var listening = false
    private val look = Runnable { check() }

    /** Called once the new stops are on the route and its build has started. */
    fun whenReady(context: Context) {
        appContext = context.applicationContext
        waited = points()
        // The preparation checks these stops, as those of a resumed trip, instead of planning its own.
        accepted(context)?.let(VoltTripPrep::resumeFrom)
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuilt() = later()

                // The preparation may repair the route: only a build that nothing follows is given up.
                override fun onRouteFailed(resultCode: Int) = later()
            },
        )
        VoltTripPrep.addListener { later() }
    }

    internal fun resetForTests() {
        waited = null
        listening = false
        main.removeCallbacks(look)
    }

    /** The preparation is told of a new route by the same event: looked at once everyone was. */
    private fun later() {
        if (waited == null) return
        main.removeCallbacks(look)
        main.post(look)
    }

    private fun check() {
        val stops = waited ?: return
        val c = RoutingController.get()
        when {
            // Started, or closed, by the driver meanwhile.
            !c.isPlanning -> waited = null

            points() != stops -> giveUp("other stops")

            c.isBuilding || Framework.nativeIsRouteBuilding() || VoltTripPrep.isWorking() -> Unit

            VoltTripPrep.state() is PrepState.WaitingForStations -> Unit

            !c.isBuilt -> giveUp("route failed")

            VoltTripPrep.applies() && VoltTripPrep.state() !is PrepState.Ready ->
                giveUp("not ready: ${VoltTripPrep.state()::class.simpleName}")

            else -> {
                waited = null
                Log.i(TAG, "New stops ready: the guidance goes on")
                c.start()
            }
        }
    }

    private fun giveUp(why: String) {
        waited = null
        Log.i(TAG, "New stops: the preview stays, $why")
        appContext?.let { Toast.makeText(it, R.string.volt_replan_check_trip, Toast.LENGTH_LONG).show() }
    }

    private fun accepted(context: Context): TripSnapshot? {
        val points = VoltTripResume.routePoints()
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return null
        val (pinned, excluded) = VoltDriverChoices.forSnapshot(TripKey.place(finish.mLat, finish.mLon))
        return TripSnapshot(
            status = TripSnapshot.Status.DRIVING,
            destination = SavedStop(finish.mLat, finish.mLon, finish.mTitle.orEmpty()),
            stops = points.filter { it.mPointType == RouteMarkType.Intermediate }.map {
                val charger = VoltAutoStops.entry(it)?.stationId
                SavedStop(it.mLat, it.mLon, it.mTitle.orEmpty(), charger, it.mIsPassed)
            },
            vehicleId = VoltGarage.selected(context)?.id,
            routing = "car",
            lastLat = null,
            lastLon = null,
            socPercent = null,
            socOrigin = null,
            socTimeMs = null,
            remainingKm = null,
            remainingS = null,
            lastActivityMs = System.currentTimeMillis(),
            pinnedIds = pinned,
            excludedIds = excluded,
        )
    }

    private fun points() = VoltTripResume.routePoints()
        .filter { it.mPointType != RouteMarkType.Start && !it.mIsPassed }
        .mapTo(HashSet()) { Triple(it.mPointType, it.mLat, it.mLon) }
}
