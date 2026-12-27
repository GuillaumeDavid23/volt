package fr.hexoria.volt.ev.charge

/** A level given during the charge: read on the car ([measured]) or typed from its dashboard. */
data class ChargeReading(val socPercent: Double, val atMs: Long, val measured: Boolean)

/** What a [ChargeReading] says of the estimate it replaces. */
data class ChargeCorrection(val expectedPercent: Double, val pace: Pace) {
    enum class Pace {
        /** As expected, or too early to tell. */
        KEPT,

        /** The station gives less than expected: a shared or limited one, or a cold battery. Which one is not known. */
        SLOWER,

        /** The level did not rise at all: the charge may never have started, or have stopped. */
        NONE,
    }
}
