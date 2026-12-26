package fr.hexoria.volt.ev.refuel

import fr.hexoria.volt.ev.fuel.BrandConfidence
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
 * @param hours the station's declared hours that day ([OpeningHours.dayRanges]), null when unknown.
 * @param brand never a certainty; [brandTrust] says how sure, null when unknown.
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
    val brandTrust: BrandConfidence? = BrandConfidence.HIGH,
    val supermarket: Boolean? = null,
    val cardPump24h: Boolean = false,
    val hours: List<Pair<Int, Int>>? = null,
) {
    /** Sure enough for a preference to follow it. */
    val brandSure: Boolean get() = brandTrust != null && brandTrust >= BrandConfidence.MEDIUM
}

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
 * @param liters what goes in at this station: what is missing from the tank once there ([RefuelAdvisor.litersAt]).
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

    /** The same when the brand is only probable. */
    private const val BRAND_PROBABLE_EUR = 0.75

    /** Detours this close are the same to a driver. */
    private const val SAME_DETOUR_S = 180.0

    /** Put in when neither the tank nor the driver says: about half of a common tank. */
    const val DEFAULT_LITERS = 30.0

    /** Size of the tank and what is in it now, litres. */
    data class TankNow(val sizeLiters: Double, val levelLiters: Double)

    /**
     * @param liters what the driver would put in ([litersToAdd]); only a guess without [tank].
     * @param tank null when its size or its level is unknown.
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
        val tank: TankNow? = null,
    )

    /** The driver's usual volume, else what is missing from the tank, never more than it takes: 0 when it is full. */
    @JvmStatic
    fun litersToAdd(tankLiters: Double?, levelLiters: Double?, usual: Double?): Double {
        val room = if (tankLiters == null || levelLiters == null) null else max(0.0, tankLiters - levelLiters)
        val wanted = usual ?: room ?: DEFAULT_LITERS
        return minOf(wanted, room ?: tankLiters ?: wanted)
    }

    /** What goes in at [s]: the way there makes room in the tank. */
    internal fun litersAt(s: FuelStop, r: Request): Double {
        val tank = r.tank ?: return r.liters
        val left = max(0.0, tank.levelLiters - (s.kmAhead + s.detourKm / 2) * r.l100km / PER_100_KM)
        return litersToAdd(tank.sizeLiters, left, r.prefs.liters)
    }

    /** The station to propose, by the ranking of [Request.prefs]; the easiest one when the tank may run dry. */
    @JvmStatic
    fun choose(stops: List<FuelStop>, r: Request): RefuelChoice? = rank(stops, r).firstOrNull()

    /**
     * [choose], but [keep] stays the answer while the car can use it: a station already named to the driver does not
     * change for a few cents from one screen or one search to the next. Not when the tank may run dry.
     */
    @JvmStatic
    fun choose(stops: List<FuelStop>, r: Request, keep: String?): RefuelChoice? {
        val ranked = rank(stops, r)
        val kept = if (r.need == FuelNeed.BREAKDOWN) null else ranked.firstOrNull { it.stop.id == keep }
        return kept ?: ranked.firstOrNull()
    }

    /** Every station the car can use, best first by [by]. */
    @JvmStatic
    @JvmOverloads
    fun rank(stops: List<FuelStop>, r: Request, by: RefuelRank = r.prefs.rank): List<RefuelChoice> {
        val fuels = accepted(r)
        val usable = usable(stops, r, fuels).sortedWith(compareBy({ it.detourS }, { it.kmAhead }))
        val reference = usable.firstOrNull { priced(it, fuels) != null } ?: usable.firstOrNull() ?: return emptyList()
        val base = priced(reference, fuels)?.second?.eurPerLiter ?: 0.0
        val all = usable.map { choice(it, reference, fuels, r) }
        return when {
            by == RefuelRank.FASTEST || r.need == FuelNeed.BREAKDOWN -> all

            by == RefuelRank.CHEAPEST -> all.sortedBy { c ->
                c.price?.let { cost(c.stop, it, base, r) }
                    ?: Double.MAX_VALUE
            }

            else -> recommended(all, base, r)
        }
    }

    /** By price and time together, but the easiest first as long as nothing beats it by enough. */
    private fun recommended(all: List<RefuelChoice>, base: Double, r: Request): List<RefuelChoice> {
        val priced = all.firstOrNull { it.price != null }
        // Hardly longer and its price is known: better than a blind stop.
        val easiest = priced?.takeIf { it.stop.detourS - all.first().stop.detourS <= SAME_DETOUR_S } ?: all.first()
        val sorted = all.sortedBy { total(it, base, r) }
        val best = sorted.first()
        val sure = best.price?.fresh == true && (!best.stop.tollUnknown || easiest.stop.tollUnknown)
        val floor = if (sure) MIN_SAVING_EUR else MIN_SAVING_UNSURE_EUR
        // The easiest stop has no usable price: nothing shows that another is cheaper.
        val better = easiest.price != null && best.price != null &&
            total(easiest, base, r) - total(best, base, r) >= floor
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
     * Fuels the vehicle takes, its own first. A flexible-fuel or LPG car is built to run on petrol too, but burns a
     * different quantity: only offered when the point is not to run dry. A risk never makes a fuel suitable: nothing
     * says that a car set to SP98 takes less, nor that one takes E10.
     */
    internal fun accepted(r: Request): List<FuelType> = when (r.fuel) {
        FuelType.DIESEL -> listOf(FuelType.DIESEL)

        FuelType.SP95_E10 -> listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98)

        FuelType.SP95 -> listOf(FuelType.SP95, FuelType.SP98) + e10(r)

        FuelType.SP98 -> listOf(FuelType.SP98) + e10(r)

        // Any mix of ethanol and petrol.
        FuelType.E85 -> listOf(r.fuel) +
            listOf(FuelType.SP95_E10, FuelType.SP95, FuelType.SP98).filter { r.need == FuelNeed.BREAKDOWN }

        FuelType.LPG -> listOf(r.fuel) +
            (listOf(FuelType.SP95, FuelType.SP98) + e10(r)).filter { r.need == FuelNeed.BREAKDOWN }
    }

    private fun e10(r: Request) = listOf(FuelType.SP95_E10).filter { r.prefs.acceptsE10 }

    /** Within reach, open and selling the fuel; the driver's preferences too, unless they leave nothing. */
    private fun usable(stops: List<FuelStop>, r: Request, fuels: List<FuelType>): List<FuelStop> {
        val selling = reachable(stops, r).filter { s -> s.open != false && s.sold.any { it in fuels } }
        if (r.need == FuelNeed.BREAKDOWN) return selling
        return selling.filter { s ->
            val near = r.prefs.maxDetourMin?.let { s.detourS <= it * S_PER_MIN } ?: true
            near && !(s.brandSure && isIn(s.brand, r.prefs.avoidedBrands))
        }.ifEmpty { selling }
    }

    private fun reachable(stops: List<FuelStop>, r: Request) =
        stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 + REACH_MARGIN_KM <= r.rangeKm }
            .ifEmpty { stops.filter { it.kmAhead >= MIN_AHEAD_KM && it.kmAhead + it.detourKm / 2 <= r.rangeKm } }

    private fun choice(s: FuelStop, from: FuelStop, fuels: List<FuelType>, r: Request): RefuelChoice {
        val (fuel, price) = priced(s, fuels) ?: (fuels.first { it in s.sold } to null)
        val reference = priced(from, fuels)?.second
        val saving = if (price == null || reference == null) {
            null
        } else {
            cost(from, reference, reference.eurPerLiter, r) - cost(s, price, reference.eurPerLiter, r)
        }
        return RefuelChoice(s, fuel, price, litersAt(s, r), saving, s.detourS - from.detourS)
    }

    private fun priced(s: FuelStop, fuels: List<FuelType>): Pair<FuelType, PumpPrice>? =
        fuels.filter { it in s.sold }.mapNotNull { f -> s.prices[f]?.takeIf { it.eurPerLiter > 0 }?.let { f to it } }
            .minByOrNull { it.second.eurPerLiter }

    /**
     * What the stop costs over the [base] price: the litres put in there, and the fuel burnt to get there and back.
     * More litres further on are fuel for the same trip, not a dearer stop.
     */
    private fun cost(s: FuelStop, price: PumpPrice, base: Double, r: Request): Double =
        litersAt(s, r) * (price.eurPerLiter - base) + s.detourKm * r.l100km / PER_100_KM * price.eurPerLiter

    /** [cost] with the driver's time and taste; last without a price. */
    private fun total(c: RefuelChoice, base: Double, r: Request): Double {
        val price = c.price ?: return Double.MAX_VALUE
        return cost(c.stop, price, base, r) + c.stop.detourS / max(1.0, r.secondsPerEuro) - taste(c.stop, r.prefs)
    }

    private fun taste(s: FuelStop, p: RefuelPrefs): Double = when {
        !isLiked(s, p) -> 0.0
        s.brandTrust == BrandConfidence.HIGH -> BRAND_EUR
        else -> BRAND_PROBABLE_EUR
    }

    private fun isLiked(s: FuelStop, p: RefuelPrefs) =
        s.brandSure && (isIn(s.brand, p.preferredBrands) || (p.supermarkets && s.supermarket == true))

    private fun isIn(brand: String?, brands: Set<String>) =
        brand != null && brands.any { it.equals(brand, ignoreCase = true) }

    private const val PER_100_KM = 100.0
    private const val S_PER_MIN = 60.0
}
