package fr.hexoria.volt.ev.refuel

/** Why a refuel is proposed. */
enum class FuelNeed {
    NONE,

    /** The tank lasts, but not with the reserve kept: a stop to choose calmly. */
    COMFORT,

    /** The tank may run dry before the destination or before a later station. */
    BREAKDOWN,
}

/**
 * The tank as the trip sees it now ([fr.hexoria.volt.ev.energy.FuelUse]).
 *
 * @param rangeKm prudent distance left in the tank.
 * @param toReserveKm distance before only the reserve is left; null when the destination comes first.
 */
data class FuelNow(val atMs: Long, val remainingKm: Double, val rangeKm: Double, val toReserveKm: Double?)

/**
 * Decides when to speak of fuel while driving, as [fr.hexoria.volt.ev.charge.ChargeWatch] does for a battery. Fuel is
 * found everywhere and filled in minutes, so the question waits until the reserve is near, or the last useful station
 * is. After a refusal it comes back only when the stop became urgent, or when half of the range left then is gone.
 */
class RefuelWatch {
    enum class Verdict { NOTHING, SEARCH, PROPOSE }

    private var refused: Pair<FuelNeed, Double>? = null
    private var proposed = false

    var need: FuelNeed = FuelNeed.NONE
        private set

    /** @param lastStationKm distance to the last station within reach, null when unknown. */
    fun update(now: FuelNow, lastStationKm: Double?): Verdict {
        val toReserve = now.toReserveKm
        need = when {
            now.rangeKm < DRY_KM || (toReserve != null && lastStationKm != null && lastStationKm <= LAST_CHANCE_KM) ->
                FuelNeed.BREAKDOWN

            toReserve != null -> FuelNeed.COMFORT

            else -> FuelNeed.NONE
        }
        if (need == FuelNeed.NONE) proposed = false
        if (need == FuelNeed.NONE || !worthAsking(now)) return Verdict.NOTHING
        // Once asked, the question stays: an estimate moving by a few kilometres must not make it blink.
        proposed = proposed || need == FuelNeed.BREAKDOWN || (toReserve ?: 0.0) <= ASK_BEFORE_RESERVE_KM
        return if (proposed) Verdict.PROPOSE else Verdict.SEARCH
    }

    fun refused(rangeKm: Double) {
        refused = need to rangeKm
        proposed = false
    }

    /** The tank was filled, a stop was added or the route changed. */
    fun restart() {
        refused = null
        proposed = false
    }

    private fun worthAsking(now: FuelNow): Boolean {
        val (level, range) = refused ?: return true
        val becameUrgent = need == FuelNeed.BREAKDOWN && level == FuelNeed.COMFORT
        return becameUrgent || now.rangeKm <= range / 2
    }

    companion object {
        /** Under this range every station passed counts, whatever the destination. */
        const val DRY_KM = 40.0

        /** About a quarter of an hour of road to choose a station before the reserve. */
        const val ASK_BEFORE_RESERVE_KM = 25.0
        const val LAST_CHANCE_KM = 8.0
    }
}
