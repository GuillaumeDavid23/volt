package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.app.ui.VoltResumeSheet
import java.lang.ref.WeakReference

/**
 * One message for a planned route that could not be built, and only once nothing builds it any more: the preparation
 * may ask again without a charger it cannot reach ([VoltTripPrep]), right away or after planning again on its worker.
 * The route it then finds, or its own answer (« no plan reaches the destination »), takes the message's place.
 *
 * A resumed trip is kept and may be asked for again. A failure not answered yet is told by the next screen (rotation).
 * Once closed, the same failure of a route asked again by itself (the car moved) is only shown on the plan.
 */
object VoltRouteFailure {
    /** What the router answered; [options]: with roads to avoid, the likely cause. */
    class Failure(val code: Int, val maps: Array<String>, val options: Boolean)

    /** The screen that shows Organic Maps' message. */
    interface Screen {
        fun showRouteFailure(failure: Failure)
    }

    /** The preparation reacts to a failure at once: later than that, it is planning, building or done. */
    private const val SETTLE_MS = 500L

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val settling = Runnable { settle() }
    private var failure: Failure? = null
    private var screen: WeakReference<Activity>? = null

    /** The failure the driver closed: the resumed trip is asked again by itself from the next places. */
    private var closed: Int? = null

    /** The driver was told that the resumed trip is saved, and no route was found since. */
    internal var toldSaved = false
        private set

    /** The plan has no route and nothing looks for one any more. */
    fun isShownOnPlan(): Boolean = RoutingController.get().let { it.isPlanning && it.isErrorEncountered } && !working()

    /** « Réessayer » on the plan. */
    fun retry(context: Context) {
        closed = null
        if (VoltTripResume.resumedTripId() != null) {
            VoltTripResume.retry(context)
        } else {
            RoutingController.get().checkAndBuildRoute()
        }
    }

    internal fun onRouteBuilt() {
        if (toldSaved) VoltResumeSheet.closeRetry()
        forget()
    }

    internal fun forget() {
        main.removeCallbacks(settling)
        failure = null
        closed = null
        toldSaved = false
    }

    /** True when VoltNav tells this failure itself, later or never; false when it is to be shown as usual. */
    @JvmStatic
    fun holds(activity: Activity, code: Int, maps: Array<String>, options: Boolean): Boolean {
        val c = RoutingController.get()
        if (!c.isPlanning || c.isBuilt) return false
        screen = WeakReference(activity)
        failure = Failure(code, maps, options)
        later()
        return true
    }

    /** The preparation is shown on [activity], maybe instead of a screen closed before the failure was told. */
    internal fun onPlanScreen(activity: Activity) {
        screen = WeakReference(activity)
        if (failure != null) later()
    }

    private fun later() {
        main.removeCallbacks(settling)
        main.postDelayed(settling, SETTLE_MS)
    }

    private fun settle() {
        val told = failure ?: return
        val c = RoutingController.get()
        // Asked again meanwhile: that build has its own end.
        val building = c.isBuilding || VoltTripResume.routeBuilding()
        if (!c.isPlanning || c.isBuilt || building) {
            failure = null
            return
        }
        if (working()) return later()
        // The plan was drawn before the preparation gave up.
        VoltTripPrep.notifyChanged()
        val activity = screen?.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return
        if (VoltTripResume.resumedTripId() == null) {
            failure = null
            (activity as? Screen)?.showRouteFailure(told)
            return
        }
        if (told.code == closed) {
            failure = null
            return
        }
        toldSaved = true
        VoltResumeSheet.askRetry(activity, VoltNoMap.message(activity, told.code)) { again ->
            failure = null
            if (again) retry(activity) else closed = told.code
        }
    }

    /** [VoltTripPrep.isWorking], replaced by JVM tests. */
    internal var working: () -> Boolean = VoltTripPrep::isWorking

    internal fun forgetForTests() {
        forget()
        screen = null
    }
}
