package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.garage.FuelType
import kotlin.math.max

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

/**
 * A station along the route.
 *
 * @param prices euros per litre by fuel sold there, only those recent enough to be compared. A fuel sold at an
 * unknown or old price is in [sold] and not here: unknown is never cheap.
 */
data class FuelStop(
    val id: String,
    val name: String?,
    val kmAhead: Double,
    val detourKm: Double,
    val detourS: Double,
    val sold: Set<FuelType>,
    val prices: Map<FuelType, Double> = emptyMap(),
)

/**
 * @param eurPerLiter null when unknown.
 * @param savingEur what this stop saves against the one with the shortest detour, fuel and time of the detour
 * counted; null when a price is unknown, 0 when it is that one.
 */
data class RefuelChoice(val stop: FuelStop, val fuel: FuelType, val eurPerLiter: Double?, val savingEur: Double?)

/** Picks the station worth stopping at: the price on the sign less what the detour costs. */
object RefuelAdvisor {
    /** Margin kept when judging that a station is within reach. */
    const val REACH_MARGIN_KM = 10.0

    /** Closer than this there is no time to read, answer and turn. */
    const val MIN_AHEAD_KM = 2.0

    /** Under this a cheaper station is not worth leaving the road for longer. */
    const val MIN_SAVING_EUR = 1.0

    /**
     * @param liters what the driver would put in.
     * @param l100km consumption of the vehicle, for the detour.
     * @param secondsPerEuro time the driver gives to save a euro
     * ([fr.hexoria.volt.ev.charge.ChargeChoicePrefs]).
     */
    data class Request(
        val fuel: FuelType,
        val need: FuelNeed,
        val rangeKm: Double,
        val liters: Double,
        val l100km: Double,
        val secondsPerEuro: Double,
        /** The driver accepts E10 in a car set to SP95 or SP98. */
        val acceptsE10: Boolean = false,
    )

    @JvmStatic
    fun choose(stops: List<FuelStop>, r: Request): RefuelChoice? {
        val fuels = accepted(r)
        val usable = reachable(stops, r).filter { s -> s.sold.any { it in fuels } }
        val easiest = usable.minWithOrNull(compareBy({ it.detourS }, { it.kmAhead })) ?: return null
        val reference = priced(easiest, fuels)
        if (r.need == FuelNeed.BREAKDOWN) return choice(easiest, reference, fuels, reference?.let { 0.0 })
        val best = usable.mapNotNull { s -> priced(s, fuels)?.let { s to it } }.minByOrNull { (s, p) -> total(s, p, r) }
        if (best == null) return choice(easiest, null, fuels, null)
        val saving = reference?.let { total(easiest, it, r) - total(best.first, best.second, r) }
        // The easiest stop has no usable price: nothing shows the other is cheaper.
        if (saving != null && saving >= MIN_SAVING_EUR) return choice(best.first, best.second, fuels, saving)
        return choice(easiest, reference, fuels, reference?.let { 0.0 })
    }

    /** Distance to the last station within reach selling this fuel, null without any. */
    @JvmStatic
    fun lastStationKm(stops: List<FuelStop>, r: Request): Double? {
        val fuels = accepted(r)
        return reachable(stops, r).filter { s -> s.sold.any { it in fuels } }.maxOfOrNull { it.kmAhead }
    }

    /**
     * Fuels the vehicle takes, its own first. A flexible-fuel or LPG car also runs on petrol, but burns a different
     * quantity: only offered when the point is not to run dry.
     */
    internal fun accepted(r: Request): List<FuelType> = when (r.fuel) {
        FuelType.DIESEL -> listOf(FuelType.DIESEL)

        FuelType.SP95_E10 -> listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98)

        FuelType.SP95 -> listOf(FuelType.SP95, FuelType.SP98) + e10(r)

        FuelType.SP98 ->
            listOf(FuelType.SP98) + e10(r) + listOf(FuelType.SP95).filter { r.need == FuelNeed.BREAKDOWN }

        FuelType.E85, FuelType.LPG -> listOf(r.fuel) +
            listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98).filter { r.need == FuelNeed.BREAKDOWN }
    }

    private fun e10(r: Request) = listOf(FuelType.SP95_E10).filter { r.acceptsE10 }

    private fun reachable(stops: List<FuelStop>, r: Request) =
        stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 + REACH_MARGIN_KM <= r.rangeKm }
            .ifEmpty { stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 <= r.rangeKm } }

    private fun priced(s: FuelStop, fuels: List<FuelType>): Pair<FuelType, Double>? =
        fuels.filter { it in s.sold }.mapNotNull { f -> s.prices[f]?.takeIf { it > 0 }?.let { f to it } }
            .minByOrNull { it.second }

    private fun total(s: FuelStop, price: Pair<FuelType, Double>, r: Request): Double {
        val detourLiters = s.detourKm * r.l100km / PER_100_KM
        return (r.liters + detourLiters) * price.second + s.detourS / max(1.0, r.secondsPerEuro)
    }

    private fun choice(s: FuelStop, price: Pair<FuelType, Double>?, fuels: List<FuelType>, saving: Double?) =
        RefuelChoice(s, price?.first ?: fuels.first { it in s.sold }, price?.second, saving)

    private const val PER_100_KM = 100.0
}
