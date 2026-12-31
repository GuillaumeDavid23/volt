package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money

/** Why the planner chose these chargers, in facts the app turns into plain sentences. */
sealed interface ChoiceReason {
    /** The plan saves [eur] against the fastest one, for [extraS] more. */
    data class Saving(val eur: Double, val extraS: Double) : ChoiceReason

    /** Charging only on the preferred networks would take [extraS] more (or is impossible when null). */
    data class PreferredCosts(val extraS: Double?) : ChoiceReason

    /** [stops] stops cost more per kWh than the driver's limit: nothing compatible under it on those legs. */
    data class OverPriceLimit(val stops: Int) : ChoiceReason

    /** [stops] stops give another kind of charge than those wanted: the trip was impossible with these alone. */
    data class OtherPower(val stops: Int) : ChoiceReason
}

object ChargeChoiceExplainer {
    /** Preferences of the reference plan: time only, no network or price preference. */
    val FASTEST = ChargeChoicePrefs(strategy = ChargeStrategy.FAST, secondsPerEuro = 0.0)

    /** Below this, a saving or a delay is not worth a sentence. */
    private const val MIN_EUR = 0.5
    private const val MIN_S = 60.0

    /**
     * Why [plan] (made with [prefs] on [route] from [soc] with [stations]) chose its chargers: compared with the
     * fastest plan and the preferred networks only, both made by [planner]. Empty without stops.
     */
    @Suppress("LongParameterList")
    fun explain(
        planner: EVRoutePlanner,
        route: List<RouteSegment>,
        soc: Double,
        stations: List<StationOnRoute>,
        prefs: PlannerPreferences,
        plan: ChargePlan,
    ): List<ChoiceReason> {
        if (plan.stops.isEmpty()) return emptyList()
        val fastest = planner.plan(
            route,
            soc,
            stations,
            prefs.copy(choice = FASTEST.copy(powers = prefs.choice.powers)),
        )
        val choice = prefs.choice
        val preferredOnly = if (choice.preferredNetworks.isEmpty()) {
            null
        } else {
            planner.plan(route, soc, stations.filter { choice.isPreferred(it.station.network) }, prefs)
        }
        val other = plan.stops.count { !choice.wants(it.stationOnRoute.station, planner.profile) }
        return explain(plan, fastest, preferredOnly, choice) +
            listOfNotNull(ChoiceReason.OtherPower(other).takeIf { other > 0 })
    }

    /**
     * [chosen]: the plan with the driver's preferences; [fastest]: the same trip with [FASTEST];
     * [preferredOnly]: charging only on the preferred networks, or null when none is set.
     */
    fun explain(
        chosen: ChargePlan,
        fastest: ChargePlan?,
        preferredOnly: ChargePlan?,
        prefs: ChargeChoicePrefs,
    ): List<ChoiceReason> {
        val reasons = ArrayList<ChoiceReason>()
        val mine = chosen.chargeCost as? Money.Known
        val fast = fastest?.takeIf { it.feasible }?.chargeCost as? Money.Known
        if (mine != null && fast != null && chosen.feasible) {
            val saved = fast.eur - mine.eur
            val extra = chosen.totalTimeS - fastest.totalTimeS
            if (saved >= MIN_EUR && extra >= 0) reasons += ChoiceReason.Saving(saved, extra)
        }
        if (prefs.preferredNetworks.isNotEmpty() &&
            chosen.stops.any { !prefs.isPreferred(it.stationOnRoute.station.network) }
        ) {
            val extra = preferredOnly?.takeIf { it.feasible }?.let { it.totalTimeS - chosen.totalTimeS }
            if (extra == null || extra >= MIN_S) reasons += ChoiceReason.PreferredCosts(extra)
        }
        val limit = prefs.maxEurPerKwh
        if (limit != null) {
            val over = chosen.stops.count { s -> s.price?.takeIf { it.known }?.eurPerKwh?.let { it > limit } == true }
            if (over > 0) reasons += ChoiceReason.OverPriceLimit(over)
        }
        return reasons
    }
}
