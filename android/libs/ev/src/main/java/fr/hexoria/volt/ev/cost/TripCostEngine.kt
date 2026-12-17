package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import kotlin.math.max
import kotlin.math.min

/** Kind of public charger, to pick the fallback price when the station's own tariff is unknown. */
enum class ChargerKind { AC, DC }

/**
 * Tariff of one charging station. Each null part is unknown; [provenance] says how far the price can be trusted
 * (operator data = [Provenance.PROVIDER]). A station tariff is used only when [reliable]; otherwise the driver's
 * fallback price for [ChargerKind] applies.
 */
data class StationTariff(
    val eurPerKwh: Double? = null,
    val eurPerMinute: Double? = null,
    /** Minutes free of the per-minute fee (OCPI min_duration), e.g. an occupancy fee after 45 min. */
    val perMinuteAfterMin: Double = 0.0,
    val sessionFeeEur: Double? = null,
    /** The operator also charges fees this tariff leaves out (time fees limited to some hours). */
    val partial: Boolean = false,
    val provenance: Provenance = Provenance.PROVIDER,
    val reliable: Boolean = false,
)

/**
 * One planned (or done) charging stop, as the charge planner gives it.
 *
 * @param storedKwh energy that ends up in the battery.
 * @param efficiency stored / delivered energy; the driver pays for the delivered energy, losses included.
 */
data class ChargeStopEnergy(
    val storedKwh: Double,
    val durationMin: Double,
    val kind: ChargerKind,
    val tariff: StationTariff? = null,
    val efficiency: Double = if (kind == ChargerKind.DC) DC_EFFICIENCY else AC_EFFICIENCY,
) {
    init {
        require(storedKwh >= 0 && durationMin >= 0) { "Negative stop" }
        require(efficiency > 0 && efficiency <= 1) { "Efficiency out of (0, 1]: $efficiency" }
    }

    val deliveredKwh: Double get() = storedKwh / efficiency

    companion object {
        /** Typical charging efficiencies; estimates until measured per vehicle. */
        const val AC_EFFICIENCY = 0.88
        const val DC_EFFICIENCY = 0.93
    }
}

/** Bill of one stop and the price of each stored kWh it gave. */
data class StopBill(val stop: ChargeStopEnergy, val paid: Money) {
    val pricePerStoredKwh: Money
        get() = when (paid) {
            is Money.Known -> if (stop.storedKwh > 0) {
                Money.of(paid.eur / stop.storedKwh, paid.provenance)
            } else {
                Money.of(0.0, paid.provenance)
            }

            is Money.Unknown -> paid
        }
}

/**
 * Cost of an electric trip under one accounting convention, so alternatives compare fairly and nothing is counted
 * twice. Energy leaves the battery first in, first out: the energy already in the battery at departure is used first
 * (valued at the home price, or [startEnergyPrice]), then each stop's energy in order.
 *
 *  - [energyUsed]: value of the energy the trip consumed. This is the figure compared between routes.
 *  - [paidOnTheWay]: what the driver pays at the stations during the trip (losses and fees included).
 *  - [keptKwh] / [keptValue]: energy bought on the way still in the battery on arrival, and its value. It is paid
 *    but not consumed, so it is not part of [energyUsed].
 *
 * Identity: energyUsed = value of departure energy used + paidOnTheWay - keptValue.
 */
data class ElectricTripCost(
    val consumedKwh: Double,
    val arrivalKwh: Double,
    val bills: List<StopBill>,
    val energyUsed: Money,
    val paidOnTheWay: Money,
    val keptKwh: Double,
    val keptValue: Money,
)

/** Cost of a trip on fuel. */
data class FuelTripCost(val liters: Double, val liters100km: Sourced<Double>, val energyUsed: Money)

object TripCostEngine {
    /**
     * @param startKwh energy in the battery at departure.
     * @param consumedKwh energy the trip uses (energy model, or measured afterwards).
     * @param startEnergyPrice price of the departure energy per kWh; null = home price of [tariffs].
     */
    @JvmStatic
    fun electric(
        startKwh: Double,
        consumedKwh: Double,
        stops: List<ChargeStopEnergy>,
        tariffs: EnergyTariffs,
        startEnergyPrice: Money? = null,
    ): ElectricTripCost {
        require(startKwh >= 0 && consumedKwh >= 0) { "Negative energy" }
        val bills = stops.map { StopBill(it, bill(it, tariffs)) }
        val lots = ArrayDeque<Lot>()
        lots.addLast(Lot(startKwh, startEnergyPrice ?: tariffs.homeKwhPrice(), bought = false))
        bills.forEach { lots.addLast(Lot(it.stop.storedKwh, it.pricePerStoredKwh, bought = true)) }

        var toConsume = consumedKwh
        var used: Money = Money.ZERO
        val kept = mutableListOf<Lot>()
        for (lot in lots) {
            val take = min(lot.kwh, toConsume)
            if (take > 0) used += lot.price.times(take)
            toConsume -= take
            val left = lot.kwh - take
            if (left > 0) kept += Lot(left, lot.price, lot.bought)
        }
        // More consumed than available: the plan is infeasible, the missing energy has no price.
        if (toConsume > EPSILON_KWH) used += Money.unknown(MISSING_ENERGY)

        val boughtKept = kept.filter { it.bought }
        val keptKwh = boughtKept.sumOf { it.kwh }
        val keptValue = boughtKept.fold(Money.ZERO) { acc, lot -> acc + lot.price.times(lot.kwh) }
        val arrival = max(0.0, startKwh + stops.sumOf { it.storedKwh } - consumedKwh)
        return ElectricTripCost(
            consumedKwh = consumedKwh,
            arrivalKwh = arrival,
            bills = bills,
            energyUsed = used,
            paidOnTheWay = bills.fold(Money.ZERO) { acc, b -> acc + b.paid },
            keptKwh = keptKwh,
            keptValue = keptValue,
        )
    }

    /** Fuel cost from a consumption in litres per 100 km. Unknown consumption gives an unknown cost. */
    @JvmStatic
    fun fuel(distanceKm: Double, liters100km: Sourced<Double>?, tariffs: EnergyTariffs): FuelTripCost? {
        val consumption = liters100km?.takeIf { it.provenance.usableInCalculations } ?: return null
        val liters = distanceKm * consumption.value / 100.0
        val price = tariffs.fuelLiterPrice()
        val cost = when (price) {
            is Money.Known -> Money.of(liters * price.eur, Money.weakest(price.provenance, consumption.provenance))
            is Money.Unknown -> price
        }
        return FuelTripCost(liters, consumption, cost)
    }

    /** What a stop costs: the station's own tariff when reliable, else the driver's fallback per-kWh price. */
    @JvmStatic
    fun bill(stop: ChargeStopEnergy, tariffs: EnergyTariffs): Money {
        val tariff = stop.tariff?.takeIf { it.reliable && it.eurPerKwh != null }
        if (tariff != null) {
            val energy = stop.deliveredKwh * (tariff.eurPerKwh ?: 0.0)
            val time = max(0.0, stop.durationMin - tariff.perMinuteAfterMin) * (tariff.eurPerMinute ?: 0.0)
            return Money.of(energy + time + (tariff.sessionFeeEur ?: 0.0), tariff.provenance)
        }
        val fallback = when (stop.kind) {
            ChargerKind.AC -> tariffs.publicAcEurPerKwh
            ChargerKind.DC -> tariffs.publicDcEurPerKwh
        } ?: return Money.unknown(if (stop.kind == ChargerKind.AC) EnergyTariffs.AC_PRICE else EnergyTariffs.DC_PRICE)
        return Money.of(stop.deliveredKwh * fallback.value, fallback.provenance)
    }

    /** Energy of one origin: the departure battery ([bought] = false) or one charging stop. */
    private class Lot(val kwh: Double, val price: Money, val bought: Boolean)

    private fun Money.times(kwh: Double): Money = when (this) {
        is Money.Known -> Money.of(eur * kwh, provenance)
        is Money.Unknown -> this
    }

    const val MISSING_ENERGY = "energy beyond the battery"
    private const val EPSILON_KWH = 1e-6
}
