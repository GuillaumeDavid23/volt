package fr.hexoria.volt.ev.nav

/**
 * Without satellites (tunnel, covered car park) the phone soon gives the network's position, hundreds of metres wide.
 * The guidance took it for the car's: it jumped along the route, went by a stop or asked for another route, and
 * « Position lost » was never said. Once the guidance has had precise positions, such a one is as good as none.
 *
 * A phone that never gives a precise one keeps what it has.
 */
class VagueFix {
    private var precise = false

    /** The guidance started or ended. */
    fun reset() {
        precise = false
    }

    /** Whether the guidance may use a position of this accuracy, in metres; 0 when the receiver gives none. */
    fun accepts(accuracyM: Double): Boolean {
        val isPrecise = accuracyM <= PRECISE_M
        precise = precise || isPrecise
        return isPrecise || !precise
    }

    private companion object {
        /** Wider than what streets between tall buildings do to a satellite position. */
        const val PRECISE_M = 100.0
    }
}
