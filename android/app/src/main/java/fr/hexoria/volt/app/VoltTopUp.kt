package fr.hexoria.volt.app

/**
 * The driver's answer to « a short charge just before arriving keeps your reserve » (Hesdin): kept for one
 * destination only, like « simulate a full battery ». A strict reserve never asks ([fr.hexoria.volt.ev.charge
 * .ChargeChoicePrefs.strictReserve]).
 */
internal object VoltTopUp {
    private var keptFor: String? = null

    /** True when the driver chose to keep the top-up for the trip to [finish]. */
    fun keeps(finish: String?): Boolean = finish != null && finish == keptFor

    /** Keep or skip it for the current destination, then plan again. */
    fun choose(keep: Boolean) {
        keptFor = if (keep) VoltTripPrep.finishKey() else null
        VoltTripPrep.onInputsChanged()
    }
}
