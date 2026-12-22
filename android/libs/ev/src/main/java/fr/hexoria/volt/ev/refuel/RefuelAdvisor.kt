package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.garage.FuelType
import kotlin.math.max

/**
 * A price at the pump, one recent enough to be compared.
 *
 * @param atS when the station declared it (UTC epoch seconds), whatever the day the file was downloaded.
 * @param fresh declared in the last two days.
 */
data class PumpPrice(val eurPerLiter: Double, val atS: Long, val fresh: Boolean = true)

/**
 * A station along the route.
 *
 * @param detourKm there and back, or what the changed route adds.
 * @param sold fuels it has now: one it is out of is left out. A fuel sold at an unknown or old price is here and not
 * in [prices]: unknown is never cheap.
 * @param oldPrices declared too long ago to be compared: shown with their date only.
 * @param open at the time the car gets there; null when its hours are unknown.
 * @param brand never a certainty; [brandSure] when sure enough for a preference to follow it.
 * @param supermarket null when unknown.
 * @param cardPump24h fuel by card at any hour: [open] then holds whatever the shop's hours, which may be over.
 * @param tollUnknown reaching it means leaving a tolled motorway and coming back: that toll may differ and VoltNav has
 * no price for it. Said to the driver, never counted as free.
 */
data class FuelStop(
    val id: String,
    val name: String?,
    val kmAhead: Double,
    val detourKm: Double,
    val detourS: Double,
    val sold: Set<FuelType>,
    val prices: Map<FuelType, PumpPrice> = emptyMap(),
    val oldPrices: Map<FuelType, PumpPrice> = emptyMap(),
    val open: Boolean? = null,
    val brand: String? = null,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val accessToConfirm: Boolean = false,
    val tollUnknown: Boolean = false,
    val brandSure: Boolean = true,
    val supermarket: Boolean? = null,
    val cardPump24h: Boolean = false,
)

/** What the driver prefers; all of it gives way when the tank may run dry. */
data class RefuelPrefs(
    val preferredBrands: Set<String> = emptySet(),
    val avoidedBrands: Set<String> = emptySet(),
    val maxDetourMin: Double? = null,
    /** What the driver usually puts in, litres; null fills the tank. */
    val liters: Double? = null,
    val rank: RefuelRank = RefuelRank.RECOMMENDED,
    /** The driver accepts E10 in a car set to SP95 or SP98. */
    val acceptsE10: Boolean = false,
    /** Supermarket stations count like a preferred brand. */
    val supermarkets: Boolean = false,
)

enum class RefuelRank {
    /** The money saved, less what the detour costs in fuel and in time: a detour for a few cents never wins. */
    RECOMMENDED,

    /** The least money spent, the fuel of the detour included. */
    CHEAPEST,

    /** The least time lost. */
    FASTEST,
}

/**
 * @param price null when unknown.
 * @param netSavingEur money really kept against the shortest detour with a known price: the difference on [liters],
 * less the fuel of the longer detour. Time is not in it, [extraS] says it, nor a toll when [FuelStop.tollUnknown].
 * Negative when this stop costs more; null when either price is unknown.
 * @param extraS time this stop takes over that same station.
 */
data class RefuelChoice(
    val stop: FuelStop,
    val fuel: FuelType,
    val price: PumpPrice?,
    val liters: Double,
    val netSavingEur: Double?,
    val extraS: Double,
)

/** Picks the station worth stopping at: the price on the sign less what the detour costs. */
object RefuelAdvisor {
    /** Margin kept when judging that a station is within reach. */
    const val REACH_MARGIN_KM = 10.0

    /** Closer than this there is no time to read, answer and turn. */
    const val MIN_AHEAD_KM = 2.0

    /** Under this a cheaper station is not worth leaving the road for longer. */
    const val MIN_SAVING_EUR = 1.0

    /** A price two days old may have moved, a toll may come on top: the saving must be larger. VoltNav's choice. */
    const val MIN_SAVING_UNSURE_EUR = 2.0

    /** What a preferred brand or a supermarket is worth to the driver: in the ranking, never in the saving shown. */
    private const val BRAND_EUR = 1.5

    /** Detours this close are the same to a driver. */
    private const val SAME_DETOUR_S = 180.0

    /** Put in when neither the tank nor the driver says: about half of a common tank. */
    const val DEFAULT_LITERS = 30.0

    /**
     * @param liters what the driver would put in ([litersToAdd]).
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
        val prefs: RefuelPrefs = RefuelPrefs(),
    )

    /** The driver's usual volume, else what is missing from the tank, never more than it takes. */
    @JvmStatic
    fun litersToAdd(tankLiters: Double?, levelLiters: Double?, usual: Double?): Double {
        val room = tankLiters?.let { it - (levelLiters ?: 0.0) }?.takeIf { it > 0 }
        val wanted = usual ?: room ?: DEFAULT_LITERS
        return minOf(wanted, room ?: wanted)
    }

    /** The station to propose, by the ranking of [Request.prefs]; the easiest one when the tank may run dry. */
    @JvmStatic
    fun choose(stops: List<FuelStop>, r: Request): RefuelChoice? = rank(stops, r).firstOrNull()

    /** Every station the car can use, best first by [by]. */
    @JvmStatic
    @JvmOverloads
    fun rank(stops: List<FuelStop>, r: Request, by: RefuelRank = r.prefs.rank): List<RefuelChoice> {
        val fuels = accepted(r)
        val usable = usable(stops, r, fuels).sortedWith(compareBy({ it.detourS }, { it.kmAhead }))
        val reference = usable.firstOrNull { priced(it, fuels) != null } ?: usable.firstOrNull() ?: return emptyList()
        val all = usable.map { choice(it, reference, fuels, r) }
        return when {
            by == RefuelRank.FASTEST || r.need == FuelNeed.BREAKDOWN -> all
            by == RefuelRank.CHEAPEST -> all.sortedBy { c -> c.price?.let { money(c.stop, it, r) } ?: Double.MAX_VALUE }
            else -> recommended(all, r)
        }
    }

    /** By price and time together, but the easiest first as long as nothing beats it by enough. */
    private fun recommended(all: List<RefuelChoice>, r: Request): List<RefuelChoice> {
        val priced = all.firstOrNull { it.price != null }
        // Hardly longer and its price is known: better than a blind stop.
        val easiest = priced?.takeIf { it.stop.detourS - all.first().stop.detourS <= SAME_DETOUR_S } ?: all.first()
        val sorted = all.sortedBy { total(it, r) }
        val best = sorted.first()
        val sure = best.price?.fresh == true && (!best.stop.tollUnknown || easiest.stop.tollUnknown)
        val floor = if (sure) MIN_SAVING_EUR else MIN_SAVING_UNSURE_EUR
        // The easiest stop has no usable price: nothing shows that another is cheaper.
        val better = easiest.price != null && best.price != null && total(easiest, r) - total(best, r) >= floor
        return if (better) sorted else listOf(easiest) + (sorted - easiest)
    }

    /** Distance to the last station within reach selling this fuel, null without any. */
    @JvmStatic
    fun lastStationKm(stops: List<FuelStop>, r: Request): Double? {
        val fuels = accepted(r)
        return reachable(stops, r).filter { s ->
            s.open != false && s.sold.any { it in fuels }
        }.maxOfOrNull { it.kmAhead }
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

    private fun e10(r: Request) = listOf(FuelType.SP95_E10).filter { r.prefs.acceptsE10 }

    /** Within reach, open and selling the fuel; the driver's preferences too, unless they leave nothing. */
    private fun usable(stops: List<FuelStop>, r: Request, fuels: List<FuelType>): List<FuelStop> {
        val selling = reachable(stops, r).filter { s -> s.open != false && s.sold.any { it in fuels } }
        if (r.need == FuelNeed.BREAKDOWN) return selling
        return selling.filter { s ->
            val near = r.prefs.maxDetourMin?.let { s.detourS <= it * S_PER_MIN } ?: true
            near && !isIn(s.brand, r.prefs.avoidedBrands)
        }.ifEmpty { selling }
    }

    private fun reachable(stops: List<FuelStop>, r: Request) =
        stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 + REACH_MARGIN_KM <= r.rangeKm }
            .ifEmpty { stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 <= r.rangeKm } }

    private fun choice(s: FuelStop, from: FuelStop, fuels: List<FuelType>, r: Request): RefuelChoice {
        val (fuel, price) = priced(s, fuels) ?: (fuels.first { it in s.sold } to null)
        val reference = priced(from, fuels)?.second
        val saving = if (price == null || reference == null) null else money(from, reference, r) - money(s, price, r)
        return RefuelChoice(s, fuel, price, r.liters, saving, s.detourS - from.detourS)
    }

    private fun priced(s: FuelStop, fuels: List<FuelType>): Pair<FuelType, PumpPrice>? =
        fuels.filter { it in s.sold }.mapNotNull { f -> s.prices[f]?.takeIf { it.eurPerLiter > 0 }?.let { f to it } }
            .minByOrNull { it.second.eurPerLiter }

    /** What the stop costs: the fuel put in and the fuel burnt to get there and back. */
    private fun money(s: FuelStop, price: PumpPrice, r: Request): Double =
        (r.liters + s.detourKm * r.l100km / PER_100_KM) * price.eurPerLiter

    /** [money] with the driver's time and taste; last without a price. */
    private fun total(c: RefuelChoice, r: Request): Double {
        val price = c.price ?: return Double.MAX_VALUE
        val taste = if (isLiked(c.stop, r.prefs)) BRAND_EUR else 0.0
        return money(c.stop, price, r) + c.stop.detourS / max(1.0, r.secondsPerEuro) - taste
    }

    private fun isLiked(s: FuelStop, p: RefuelPrefs) =
        s.brandSure && (isIn(s.brand, p.preferredBrands) || (p.supermarkets && s.supermarket == true))

    private fun isIn(brand: String?, brands: Set<String>) =
        brand != null && brands.any { it.equals(brand, ignoreCase = true) }

    private const val PER_100_KM = 100.0
    private const val S_PER_MIN = 60.0
}
