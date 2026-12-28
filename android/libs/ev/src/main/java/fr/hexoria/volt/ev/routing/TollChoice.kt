package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.routing.TollChoice.MIN_GAIN_RATIO
import fr.hexoria.volt.ev.routing.TollChoice.MIN_GAIN_S

/**
 * The router shows its fastest route first, even when tolls gain almost nothing (Amiens → Arras: 102 km by the
 * A29 and the A1 in 1 h 10, against 63 km on the D929 in 1 h 13). A tolled route is worth showing first only when it
 * saves at least [MIN_GAIN_S] and [MIN_GAIN_RATIO] of the toll-free time: the engine's own rule
 * (libs/routing/volt_route_choice.hpp, ChoiceParams), which the trip preparation applies with charging counted.
 */
object TollChoice {
    const val MIN_GAIN_S = 5 * 60.0
    const val MIN_GAIN_RATIO = 0.05

    /**
     * Index of the toll-free route to show instead of the [shown] tolled one, or [shown] when tolls are worth it, when
     * the shown route has none, or when a toll length is unknown (never guessed).
     */
    @JvmStatic
    fun pick(routes: List<RouteVariant>, shown: Int): Int {
        val tolled = routes.getOrNull(shown)?.takeIf { it.toll is TollInfo.Tolled } ?: return shown
        val free = routes.indices
            .filter { it != shown && routes[it].toll == TollInfo.None }
            .minByOrNull { routes[it].facts.totalTimeS } ?: return shown
        val freeS = routes[free].facts.totalTimeS
        val gainS = freeS - tolled.facts.totalTimeS
        return if (gainS < MIN_GAIN_S || gainS < MIN_GAIN_RATIO * freeS) free else shown
    }
}
