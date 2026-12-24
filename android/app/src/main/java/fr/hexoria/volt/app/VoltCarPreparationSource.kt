package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarPreparation
import fr.hexoria.volt.ev.trip.PrepState

/** The phone's trip preparation for the car: the same rule for Start, in words short enough for its screen. */
class VoltCarPreparationSource(private val context: Context) : VoltCarPreparation.Source {
    private val listeners = mutableMapOf<Runnable, () -> Unit>()

    override fun state(): VoltCarPreparation.State =
        state(context, VoltTripPrep.state(), VoltTripPrep.canStart(), VoltTripPrep.isAssumingFull())

    override fun waitsForPosition(): Boolean = VoltTripResume.waitsForPosition()

    override fun onPlanningClosed() = VoltTripResume.onPlanningClosed()

    override fun addListener(listener: Runnable) {
        val l: () -> Unit = { listener.run() }
        listeners.put(listener, l)?.let(VoltTripPrep::removeListener)
        VoltTripPrep.addListener(l)
    }

    override fun removeListener(listener: Runnable) {
        listeners.remove(listener)?.let(VoltTripPrep::removeListener)
    }

    companion object {
        /** All the work in progress is one text: the car is redrawn for a result, not for each step. */
        @VisibleForTesting
        internal fun state(
            context: Context,
            state: PrepState,
            canStart: Boolean,
            assumedFull: Boolean,
        ): VoltCarPreparation.State {
            val text = when (state) {
                is PrepState.Idle -> if (canStart) null else context.getString(R.string.volt_car_prep_busy)
                is PrepState.NeedsBattery -> context.getString(R.string.volt_car_prep_level)
                is PrepState.Unreachable -> context.getString(unreachable(state.reason))
                is PrepState.Ready -> ready(context, state, assumedFull)
                else -> context.getString(R.string.volt_car_prep_busy)
            }
            return VoltCarPreparation.State(
                if (canStart) state.generation else 0,
                canStart,
                state is PrepState.NeedsBattery,
                state is PrepState.Unreachable,
                text,
            )
        }

        private fun unreachable(reason: PrepState.Reason) = when (reason) {
            PrepState.Reason.STATIONS_UNAVAILABLE, PrepState.Reason.STATIONS_ERROR -> R.string.volt_car_prep_unchecked
            PrepState.Reason.ROUTE_FAILED -> R.string.volt_car_prep_route_failed
            else -> R.string.volt_car_prep_unreachable
        }

        private fun ready(context: Context, state: PrepState.Ready, assumedFull: Boolean): String? {
            val plan = state.plan ?: return null
            val stops = plan.stops.size
            val charges = when (stops) {
                0 -> context.getString(R.string.volt_car_prep_no_charge)
                else -> context.resources.getQuantityString(R.plurals.volt_car_prep_charges, stops, stops)
            }
            val tight = plan.lowFirstLeg || state.check?.comfortable == false
            return listOfNotNull(
                charges,
                context.getString(R.string.volt_car_prep_tight).takeIf { tight },
                context.getString(R.string.volt_car_prep_assumed_full).takeIf { assumedFull },
            ).joinToString(" · ")
        }
    }
}
