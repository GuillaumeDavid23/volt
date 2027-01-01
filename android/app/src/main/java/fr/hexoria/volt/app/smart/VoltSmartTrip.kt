package fr.hexoria.volt.app.smart

import android.content.Context
import android.util.Log
import fr.hexoria.volt.app.VoltDriveRoutes
import fr.hexoria.volt.app.VoltPreferredRoute
import fr.hexoria.volt.app.VoltRouteAlternatives
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.smart.TripAdvisor
import fr.hexoria.volt.ev.smart.TripMoney
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import kotlin.math.roundToInt

/**
 * The advice of [TripAdvisor] on the routes of the trip being prepared, electric ([VoltTripPrep]) or not
 * ([VoltDriveRoutes]). Reads what they already worked out, never plans anything itself. Main thread only.
 */
object VoltSmartTrip {
    private const val TAG = "VoltSmart"

    /** The last advice and the trip it was for: kept on screen while the chosen route is planned. */
    private var last: Pair<String, TripAdvice>? = null

    /** Null when the planner is off or has nothing for this trip yet. */
    fun advice(context: Context): TripAdvice? {
        if (!VoltSmart.isOn(context)) return null
        val trip = VoltTripPrep.finishKey() ?: return null
        val electric = VoltTripPrep.applies()
        val options = if (electric) VoltTripPrep.options.all else VoltDriveRoutes.current(context)
        val shown = options.firstOrNull { it.active }
        // An estimate alone would say « the only route » before the others are known.
        val settled = shown != null && (!electric || shown.checked)
        if (!settled) return last?.takeIf { it.first == trip && VoltTripPrep.isWorking() }?.second
        val mine = shown.id.takeIf { VoltPreferredRoute.isDrivers() }
        val advice = of(context, options, mine) ?: return null
        last = trip to advice
        return advice
    }

    /** [mine]: the route the driver picked, always proposed. Null without any route to go by. */
    private fun of(context: Context, options: List<TripOption>, mine: TripOptionId?): TripAdvice? {
        val figures = options.map { figures(context, it) }
        val advisor = TripAdvisor(VoltSmart.style(context), VoltSmart.limits(context))
        val engine = figures.minByOrNull { it.id.variant }?.id
        return advisor.advise(figures, engine, mine).takeIf { it.cards.isNotEmpty() }
    }

    private fun figures(context: Context, option: TripOption): RouteFigures {
        val priced = option.copy(tollPrice = VoltTolls.of(context, option) ?: option.tollPrice)
        return RouteFigures(
            priced,
            TripMoney(priced.energyCost, RouteFigures.tollOf(priced)),
            VoltRouteAlternatives.roads(option),
        )
    }

    /**
     * The route to show instead of the active one, null to keep it: the recommended one, once every toll is priced
     * (a price that comes later would change the choice under the driver's eyes; the callers are told again then).
     */
    internal fun better(context: Context, options: List<TripOption>): TripOption? {
        val shown = options.firstOrNull { it.active && it.checked } ?: return null
        val advice = of(context, options, null)
        if (VoltTolls.isWorking()) return null
        val best = advice?.recommended ?: return null
        if (best.id == shown.id) return null
        val min = ((best.route.totalS - shown.totalS) / S_PER_MIN).roundToInt()
        Log.i(TAG, "Route ${best.id.variant} recommended to a ${VoltSmart.style(context)} driver ($min min)")
        return options.firstOrNull { it.id == best.id }
    }

    /** The driver taps a card. */
    fun choose(option: TripOption) =
        if (VoltTripPrep.applies()) VoltTripPrep.chooseAlternative(option) else VoltDriveRoutes.choose(option)

    internal fun forget() {
        last = null
    }

    private const val S_PER_MIN = 60.0
}
