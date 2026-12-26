package fr.hexoria.volt.app

/**
 * The driver's answer to « a short charge keeps your reserve » (Hesdin), keep or skip: remembered for one
 * destination only, like « simulate a full battery ». A strict reserve never asks ([fr.hexoria.volt.ev.charge
 * .ChargeChoicePrefs.strictReserve]).
 */
internal object VoltTopUp {
    private var answer: Pair<String, Boolean>? = null

    /** What the driver chose for the trip to [finish]; null when they were not asked or did not answer. */
    fun keeps(finish: String?): Boolean? = answer?.takeIf { it.first == finish }?.second

    /** Keep or skip it for the current destination, then plan again. */
    fun choose(keep: Boolean) {
        answer = VoltTripPrep.finishKey()?.let { it to keep }
        VoltTripPrep.onInputsChanged()
    }
}
