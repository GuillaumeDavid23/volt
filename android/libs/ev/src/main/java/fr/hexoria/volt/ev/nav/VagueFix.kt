package fr.hexoria.volt.ev.nav

/**
 * Without satellites (tunnel, covered car park), or when the driver only allowed the approximate position, the phone
 * gives the network's position, hundreds of metres wide. The guidance took it for the car's: it jumped along the
 * route, went by a stop or asked for another route, and « Position lost » was never said. For the guidance, such a
 * one is as good as none.
 */
object VagueFix {
    /** Wider than what streets between tall buildings do to a satellite position. */
    private const val PRECISE_M = 100.0

    /** Whether the guidance may use a position of this accuracy, in metres; 0 when the receiver gives none. */
    fun guides(accuracyM: Double): Boolean = accuracyM <= PRECISE_M
}
