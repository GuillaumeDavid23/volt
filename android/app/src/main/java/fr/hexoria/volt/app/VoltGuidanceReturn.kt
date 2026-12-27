package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import app.organicmaps.MwmApplication
import app.organicmaps.R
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
 *
 * The same after VoltNav died while guiding a moment ago and the driver tapped « Reprendre » ([afterInterruption]).
 */
internal object VoltGuidanceReturn {
    private const val TAG = "VoltReplan"
    private const val RESUME_WITHIN_MS = 120_000L
    private val main = Handler(Looper.getMainLooper())

    /** The points accepted, null when nothing waits. Their order is left to the router. */
    private var waited: Set<Triple<RouteMarkType, Double, Double>>? = null
    private var appContext: Context? = null
    private var listening = false

    /** « Reprendre » was tapped at this time: the car's position is waited for too, not for ever. */
    private var resumedAtMs: Long? = null

    /** The car of the trip taken up: with another one, the driver looks at the plan first. */
    private var resumedCar: String? = null
    private val look = Runnable { check() }

    /** Called once the new stops are on the route and its build has started. */
    fun whenReady(context: Context) {
        resumedAtMs = null
        wait(context)
        // The preparation checks these stops, as those of a resumed trip, instead of planning its own.
        accepted(context)?.let(VoltTripPrep::resumeFrom)
    }

    /** The trip that was guided until VoltNav closed is back in planning, at the driver's request. */
    fun afterInterruption(context: Context) {
        resumedAtMs = SystemClock.elapsedRealtime()
        resumedCar = VoltGarage.selected(context)?.id
        wait(context)
    }

    /** The driver picked another route of the trip taken up: they start it themselves. */
    fun onRouteChosen() {
        if (resumedAtMs != null) waited = null
    }

    private fun wait(context: Context) {
        appContext = context.applicationContext
        waited = points()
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
        resumedAtMs = null
        listening = false
        main.removeCallbacks(look)
    }

    /** The preparation is told of a new route by the same event: looked at once everyone was. */
    fun later() {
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

            // The driver does something else by now: a guidance starting by itself would surprise.
            resumedAtMs?.let { outdated(it) } == true -> waited = null

            points() != stops -> giveUp("other stops")

            stillWorking(c) -> Unit

            !c.isBuilt -> giveUp("route failed")

            VoltTripPrep.applies() && VoltTripPrep.state() !is PrepState.Ready ->
                giveUp("not ready: ${VoltTripPrep.state()::class.simpleName}")

            else -> {
                waited = null
                Log.i(TAG, "Route ready: the guidance goes on")
                c.start()
            }
        }
    }

    private fun stillWorking(c: RoutingController): Boolean =
        c.isBuilding || VoltTripResume.routeBuilding() || VoltTripPrep.isWorking() ||
            VoltTripPrep.state() is PrepState.WaitingForStations ||
            // Not the last known place: the route is built again from the car, or [later] is called.
            (c.isBuilt && resumedAtMs != null && VoltTripResume.waitsForPosition())

    private fun outdated(sinceMs: Long): Boolean {
        val ctx = appContext ?: return true
        val shown = (ctx as? MwmApplication)?.topActivity != null
        val sameCar = VoltGarage.selected(ctx)?.id == resumedCar
        return !shown || !sameCar || SystemClock.elapsedRealtime() - sinceMs > RESUME_WITHIN_MS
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
