package fr.hexoria.volt.app

import fr.hexoria.volt.ev.TopUpChoice

/**
 * The driver's answer to « a short charge keeps your reserve » (Hesdin), keep or skip: remembered for one
 * destination only, like « simulate a full battery ». A strict reserve never asks ([fr.hexoria.volt.ev.charge
 * .ChargeChoicePrefs.strictReserve]).
 */
internal object VoltTopUp {
    private var answer: Pair<String, Boolean>? = null

    /** What the driver chose for the trip to [finish]; null when they were not asked or did not answer. */
    fun keeps(finish: String?): Boolean? = answer?.takeIf { it.first == finish }?.second

    /** Driving time of the route without any charging stop, by destination. */
    private var direct: Pair<String, Double>? = null

    /** What the stop really added, by charger: still said once the stop is skipped. */
    private var added: Pair<String, Double>? = null

    /** The route to [finish] as built, before any charging stop is put on it. */
    fun builtWithoutStops(finish: String?, driveS: Double) {
        direct = finish?.let { it to driveS }
    }

    /**
     * What keeping [choice] adds. The planner only knows the charger's distance from the road; once the route goes
     * by it, the router says what the way there and back costs. [totalS] is the trip shown, with [stops] charges.
     */
    fun extraS(choice: TopUpChoice, finish: String?, totalS: Double?, stops: Int): Double {
        val id = choice.stop.stationOnRoute.station.id
        val without = direct?.takeIf { it.first == finish }?.second
        if (choice.kept && stops == 1 && totalS != null) {
            // Less than the charge itself: another road was built meanwhile, nothing to compare.
            without?.let { totalS - it }?.takeIf { it >= choice.stop.chargeTimeS }?.let { added = id to it }
        }
        return added?.takeIf { it.first == id }?.second ?: choice.extraS
    }

    /** Keep or skip it for the current destination, then plan again. */
    fun choose(keep: Boolean) {
        answer = VoltTripPrep.finishKey()?.let { it to keep }
        VoltTripPrep.onInputsChanged()
    }
}
