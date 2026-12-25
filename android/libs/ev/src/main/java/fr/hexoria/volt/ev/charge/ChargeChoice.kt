package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.StationTariff
import fr.hexoria.volt.ev.cost.TripCostEngine
import java.text.Normalizer

/**
 * How much extra time the driver accepts per euro saved (values chosen by Guillaume on 17/12, to tune with
 * simulations): saving a few cents can never justify a long detour.
 */
enum class ChargeStrategy(val secondsPerEuro: Double) {
    FAST(30.0),
    BALANCED(2 * 60.0),
    ECONOMY(4 * 60.0),
}

/**
 * The driver's charging preferences for one vehicle. Everything is a preference weighed against time, never a hard
 * rule: an avoided network or a price above [maxEurPerKwh] is still used when the trip needs it. Network names are
 * compared by [Networks.key]. The default works with no configuration.
 *
 * @param subscriptions price per kWh the driver pays on a network with their subscription, by network key.
 */
data class ChargeChoicePrefs(
    val strategy: ChargeStrategy = ChargeStrategy.BALANCED,
    /** Advanced setting: overrides the strategy's seconds per euro. */
    val secondsPerEuro: Double? = null,
    val preferredNetworks: Set<String> = emptySet(),
    val avoidedNetworks: Set<String> = emptySet(),
    val subscriptions: Map<String, Double> = emptyMap(),
    val maxEurPerKwh: Double? = null,
    val maxDetourMin: Double? = null,
    /** Battery wanted at the destination; null keeps VoltNav's default ([PlannerPreferences.arrivalMinSocPercent]). */
    val arrivalReservePercent: Double? = null,
    /**
     * Strict reserve: never arrive under [arrivalReservePercent], even by a point, so a short top-up just before
     * arriving is always kept. Otherwise the reserve is a wish: such a top-up is offered, not imposed (Hesdin).
     */
    val strictReserve: Boolean = false,
) {
    val secondsPerEuroSaved: Double get() = secondsPerEuro ?: strategy.secondsPerEuro

    fun isPreferred(network: String?) = preferredNetworks.isNotEmpty() && Networks.key(network) in preferredKeys
    fun isAvoided(network: String?) = Networks.key(network) in avoidedKeys
    fun subscription(network: String?): Double? = subscriptionKeys[Networks.key(network)]

    /**
     * Perceived seconds a stop costs beyond its real time and money: avoided network, network outside the preferred
     * ones, price per kWh above [maxEurPerKwh] or detour beyond [maxDetourMin]. The planner and the replacement
     * choice weigh chargers with this same rule.
     */
    fun penaltyS(network: String?, eurPerKwh: Double?, detourMin: Double): Double {
        var s = when {
            isAvoided(network) -> AVOIDED_PENALTY_S
            preferredNetworks.isNotEmpty() && !isPreferred(network) -> NOT_PREFERRED_PENALTY_S
            else -> 0.0
        }
        val max = maxEurPerKwh
        if (max != null && eurPerKwh != null && eurPerKwh > max) s += OVER_LIMIT_PENALTY_S
        val maxDetour = maxDetourMin
        if (maxDetour != null && detourMin > maxDetour) s += OVER_LIMIT_PENALTY_S
        return s
    }

    private val preferredKeys by lazy { preferredNetworks.map(Networks::key).toSet() }
    private val avoidedKeys by lazy { avoidedNetworks.map(Networks::key).toSet() }
    private val subscriptionKeys by lazy { subscriptions.mapKeys { Networks.key(it.key) } }

    companion object {
        /** Perceived cost of a stop on a network the driver wants to avoid. */
        const val AVOIDED_PENALTY_S = 30 * 60.0

        /** Perceived cost of a stop outside the preferred networks, when some are set. */
        const val NOT_PREFERRED_PENALTY_S = 6 * 60.0

        /** Perceived cost of a price above [maxEurPerKwh], or of a detour beyond [maxDetourMin]. */
        const val OVER_LIMIT_PENALTY_S = 20 * 60.0
    }
}

/** Network names as the IRVE data writes them vary (« IZIVIA FAST », « Izivia »): one comparable key. */
object Networks {
    fun key(name: String?): String {
        if (name.isNullOrBlank()) return ""
        val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()
        return plain.split(NON_ALNUM).filter { it.isNotEmpty() && it !in NOISE }.joinToString(" ")
    }

    /** Open to other makes, but only through its own app (tesla.com, « Supercharging other EVs »). */
    fun isTesla(network: String?): Boolean = key(network).split(' ').first() == "tesla"

    /**
     * The networks with the most chargers of at least [minKw], each under its most common spelling: the list the
     * driver picks preferred and avoided networks from.
     */
    fun ranking(stations: List<ChargingStation>, minKw: Double = 50.0, limit: Int = 30): List<String> =
        stations.asSequence()
            .filter { it.maxPowerKw >= minKw && !it.network.isNullOrBlank() }
            .groupBy { key(it.network) }
            .filterKeys { it.isNotEmpty() }
            .values
            .sortedByDescending { it.size }
            .take(limit)
            .map { group -> group.groupingBy { it.network!!.trim() }.eachCount().maxBy { it.value }.key }

    private val ACCENTS = Regex("\\p{M}+")
    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val NOISE =
        setOf("fast", "france", "sas", "sa", "hpc", "charging", "charge", "recharge", "network", "reseau")
}

/**
 * What one stop costs, for the planner and the explanations. The station's own tariff when the data has a reliable
 * one, else the driver's subscription on that network, else the driver's fallback public price, marked [known]
 * false: an estimated price is never shown as the station's price.
 */
class ChargePricing(
    private val tariffOf: (ChargingStation, Int?) -> StationTariff? = { _, _ -> null },
    private val fallback: EnergyTariffs = EnergyTariffs(),
    private val prefs: ChargeChoicePrefs = ChargeChoicePrefs(),
) {
    /** [partial]: the operator may add fees the data leaves out (occupancy at some hours). */
    data class Price(val money: Money, val known: Boolean, val eurPerKwh: Double?, val partial: Boolean = false)

    /** [minuteOfDay]: when the car charges there, for prices that depend on the hour; null if unknown. */
    fun price(station: ChargingStation, storedKwh: Double, durationS: Double, minuteOfDay: Int? = null): Price {
        val kind = if (station.maxPowerKw > AC_MAX_KW) ChargerKind.DC else ChargerKind.AC
        val subscription = prefs.subscription(station.network)
        val own = tariffOf(station, minuteOfDay)?.takeIf { it.reliable && it.eurPerKwh != null }
        val tariff = when {
            subscription != null -> StationTariff(eurPerKwh = subscription, reliable = true)
            else -> own
        }
        val stop = ChargeStopEnergy(storedKwh, durationS / S_PER_MIN, kind, tariff)
        val money = TripCostEngine.bill(stop, fallback)
        val perKwh = (money as? Money.Known)?.let { if (stop.deliveredKwh > 0) it.eur / stop.deliveredKwh else null }
        return Price(money, tariff != null, perKwh ?: tariff?.eurPerKwh, subscription == null && own?.partial == true)
    }

    /** Price per kWh used to rank close chargers before the search, or null when unknown. */
    fun knownEurPerKwh(station: ChargingStation): Double? =
        prefs.subscription(station.network) ?: tariffOf(station, null)?.takeIf { it.reliable }?.eurPerKwh

    private companion object {
        const val AC_MAX_KW = 43.0
        const val S_PER_MIN = 60.0
    }
}
