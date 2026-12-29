package fr.hexoria.volt.app

import android.util.Log
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RouteChoice
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptions
import kotlin.math.roundToInt

/**
 * The route card the driver tapped, until the preparation's first final result says whether it was kept
 * ([RouteChoice]): a route that could not be validated is told in the panel and on its card, never dropped in
 * silence (campaign 4, A5 Amiens 30 %).
 */
object VoltRouteChoice {
    private const val TAG = "VoltTrip"
    private val choice = RouteChoice()

    /** The last chosen route that could not be validated; null once another choice or trip comes. */
    @Volatile
    var notKept: RouteChoice.Outcome.NotKept? = null
        private set

    fun chose(option: TripOption, trip: String?, generation: Int) {
        notKept = null
        choice.chose(option, trip, generation, VoltRouteAlternatives.corridor(option)?.lengthKm)
        Log.i(TAG, "Driver chose route ${option.variant} (${option.distanceKm.roundToInt()} km)")
    }

    /** A new destination: nothing to tell about the previous one. */
    fun clear() {
        notKept = null
        choice.clear()
    }

    /** The preparation changed; [plannedKm] is the length of the route it plans on, without stops. */
    fun judge(state: PrepState, plannedKm: Double?, trip: String?, options: TripOptions) {
        VoltAcceptedStops.judge(state)
        when (val outcome = choice.judge(state, plannedKm, trip)) {
            is RouteChoice.Outcome.NotKept -> {
                Log.i(
                    TAG,
                    "Chosen route ${outcome.variant} (${outcome.km.roundToInt()} km) not kept: ${outcome.reason}",
                )
                notKept = outcome
                options.notKept(outcome.variant)
            }

            RouteChoice.Outcome.Kept -> notKept = null

            null -> Unit
        }
    }
}
