package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumeGate

/**
 * « Démarrer » after « Reprendre », on the phone and in the car: refused until the trip is wholly back (its position,
 * its route, its charges checked), then allowed anyway when that never ends ([ResumeGate]). Main thread.
 */
internal object VoltResumeStart {
    private const val TAG = "VoltTrip"
    private val gate = ResumeGate()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var listening = false

    /** The driver was told what is missing and leaves: this one start passes. */
    private var anyway = false

    /** The screens are told once the wait has lasted too long: the car shows its button then. */
    private val tooLong = Runnable { VoltTripPrep.notifyChanged() }

    /** « Reprendre » was tapped, or the trip came back in the car. */
    fun begin() {
        anyway = false
        gate.reset()
        if (!listening) {
            listening = true
            // Looked at once everyone was told: a wait that is over is forgotten, the next one has its own time.
            VoltTripPrep.addListener { main.post { look() } }
        }
        look()
    }

    /** What the trip taken up still lacks before a start; false for any other trip. */
    private fun pending(): Boolean = VoltTripResume.waitsForPosition() || isRestoring()

    /** The charges of the trip taken up are still to be found again and checked. */
    fun isRestoring(): Boolean = VoltTripResume.resumedTripId() != null && chargesPending()

    private fun chargesPending(): Boolean {
        if (!VoltTripPrep.applies()) return false
        val state = VoltTripPrep.state()
        return VoltResumedStops.waits || VoltTripPrep.isWorking() || state is PrepState.Idle ||
            state is PrepState.WaitingForStations
    }

    private fun look(): ResumeGate.Answer {
        val answer = gate.look(pending(), SystemClock.elapsedRealtime())
        main.removeCallbacks(tooLong)
        if (answer == ResumeGate.Answer.WAIT) main.postDelayed(tooLong, ResumeGate.PATIENCE_MS)
        return answer
    }

    /** The wait lasted too long and there is a route to follow: the driver may leave on it. */
    fun mayLeaveAnyway(): Boolean = look() == ResumeGate.Answer.ANYWAY && RoutingController.get().isBuilt

    /** The driver taps « Partir quand même », on the phone or in the car. */
    fun leaveAnyway() {
        anyway = mayLeaveAnyway()
    }

    /** This start was accepted by the driver; whatever is still worked out never touches the guided route. */
    fun passes(): Boolean {
        if (!anyway) return false
        anyway = false
        if (!mayLeaveAnyway()) return false
        Log.w(TAG, "Resumed trip started unchecked: ${VoltTripPrep.state()::class.simpleName}, ${stops()} charges")
        VoltTripPrep.prep.reset()
        return true
    }

    /** Refused for now: says [why], or offers to leave anyway when the wait has lasted too long. */
    fun refuse(context: Context, why: Int) {
        val activity = MwmApplication.from(context).topActivity
        if (activity == null || !mayLeaveAnyway()) {
            Toast.makeText(context, why, Toast.LENGTH_LONG).show()
            return
        }
        MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
            .setTitle(R.string.volt_resume_anyway_title)
            .setMessage(missing(context))
            .setNegativeButton(R.string.volt_resume_anyway_wait, null)
            .setPositiveButton(app.organicmaps.car.R.string.volt_car_start_anyway) { _, _ ->
                leaveAnyway()
                RoutingController.get().start()
            }
            .show()
    }

    /** What is not checked, in one sentence. */
    fun missing(context: Context): String = context.getString(
        when {
            !chargesPending() && VoltTripPrep.state() !is PrepState.Unreachable -> R.string.volt_resume_anyway_position
            stops() > 0 -> R.string.volt_resume_anyway_charges
            else -> R.string.volt_resume_anyway_no_charge
        },
    )

    private fun stops() = VoltAutoStops.ahead().size

    internal fun resetForTests() {
        anyway = false
        gate.reset()
        main.removeCallbacks(tooLong)
    }
}
