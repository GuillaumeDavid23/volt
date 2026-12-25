package fr.hexoria.volt.ev.refuel

/**
 * A refuel proposed while driving.
 *
 * @param choice null when no station known on the route is within reach.
 * @param rangeKm prudent distance left in the tank, whatever the stop.
 */
data class FuelProposal(val need: FuelNeed, val choice: RefuelChoice?, val rangeKm: Double) {
    /** The same one after [drivenKm] more; null once the station is too near or passed. */
    fun after(drivenKm: Double, need: FuelNeed, rangeKm: Double): FuelProposal? {
        val c = choice ?: return copy(need = need, rangeKm = rangeKm)
        val km = c.stop.kmAhead - drivenKm
        if (km < RefuelAdvisor.MIN_AHEAD_KM) return null
        return FuelProposal(need, c.copy(stop = c.stop.copy(kmAhead = km)), rangeKm)
    }

    /** Without any station, only a real risk is worth a word. */
    fun worthSaying(): FuelProposal? = takeIf { choice != null || need == FuelNeed.BREAKDOWN }

    companion object {
        /** No list of stations on the phone: the risk is still said, null when there is none. */
        fun withoutStations(need: FuelNeed, rangeKm: Double): FuelProposal? =
            FuelProposal(need, null, rangeKm).worthSaying()
    }
}

/** How VoltNav names the route stops it adds for fuel, so that they are known again after a restart. */
object FuelStopMarks {
    const val TITLE_PREFIX = "⛽ "

    @JvmStatic
    fun title(station: String): String = TITLE_PREFIX + station

    @JvmStatic
    fun isFuelStop(title: String?): Boolean = title?.startsWith(TITLE_PREFIX) == true
}
