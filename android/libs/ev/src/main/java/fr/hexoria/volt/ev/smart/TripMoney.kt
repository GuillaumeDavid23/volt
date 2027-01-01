package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.ElectricTripCost
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.toll.TollEstimate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What one route costs, each euro in one place only (docs/volt/PLANIFICATEUR_INTELLIGENT.md, « Finance »):
 *
 *  - [energyUsed]: value of the energy the trip consumes, the figure compared between routes;
 *  - [paidOnTheWay]: what the driver pays at the chargers during the trip, losses and fees included;
 *  - [kept]: value of the energy bought on the way and still in the battery on arrival: paid, not lost;
 *  - [toll].
 *
 * @param paidOnTheWay null for a car that burns fuel: nobody knows when its driver fills up.
 */
data class TripMoney(
    val energyUsed: Money,
    val toll: TollEstimate,
    val paidOnTheWay: Money? = null,
    val kept: Money? = null,
) {
    /** Energy and tolls: the cost of the trip. Unknown as soon as one part is, never a partial sum. */
    val total: Money get() = energyUsed + toll.money

    /** What leaves the driver's account during the trip; null when nobody can say ([paidOnTheWay]). */
    val spent: Money? get() = paidOnTheWay?.plus(toll.money)

    /** Energy the driver bought on the way, whatever its price is worth. */
    private val bought: Double get() = known(paidOnTheWay) - known(kept)

    /** The rest was already in the car, or is fuel. */
    private val brought: Double get() = known(energyUsed) - bought

    private val estimated: Boolean
        get() = (energyUsed as? Money.Known)?.provenance in setOf(Provenance.ESTIMATED, Provenance.SIMULATED)

    /**
     * How much less this route costs than [other]; null when a price is missing on either side. Two routes of the same
     * car share their doubts: a price per kWh 20 % too high is too high on both, so only what differs may be off.
     */
    fun savedOn(other: TripMoney): Saving? {
        val mine = total as? Money.Known ?: return null
        val theirs = other.total as? Money.Known ?: return null
        val gap = abs(known(energyUsed) - known(other.energyUsed))
        var doubt = gap * CONSUMPTION_DOUBT
        if (estimated || other.estimated) {
            doubt += abs(bought - other.bought) * PRICE_DOUBT + abs(brought - other.brought) * PRICE_DOUBT
        }
        return Saving(cents(theirs.eur - mine.eur), cents(doubt), estimated || other.estimated)
    }

    companion object {
        /**
         * An indicative price per kWh against the real one: public prices of one kind of charger go from 0.50 to
         * 0.79 € around the 0.60 € of [fr.hexoria.volt.ev.cost.TariffDefaults].
         */
        const val PRICE_DOUBT = 0.25

        /** Spread of the energy model with published figures ([fr.hexoria.volt.ev.energy.EnergyUncertainty]). */
        const val CONSUMPTION_DOUBT = 0.10

        private const val CENTS = 100.0

        /** From the first in, first out account of an electric trip. */
        fun electric(cost: ElectricTripCost, toll: TollEstimate) =
            TripMoney(cost.energyUsed, toll, cost.paidOnTheWay, cost.keptValue)

        private fun known(money: Money?): Double = (money as? Money.Known)?.eur ?: 0.0

        private fun cents(eur: Double): Double = (eur * CENTS).roundToInt() / CENTS
    }
}

/**
 * Money one route saves on another, [eur] negative when it costs more, true within [doubtEur].
 *
 * @param estimated a price behind it is indicative: said as an estimate, never as a promise.
 */
data class Saving(val eur: Double, val doubtEur: Double, val estimated: Boolean) {
    /** What is saved even if the doubt goes the wrong way, 0 when nothing is sure. */
    val sureEur: Double get() = (eur - doubtEur).coerceAtLeast(0.0)

    /** Worth telling the driver: at least [minEur], and still a saving in the worst case. */
    fun isReal(minEur: Double = WORTH_TELLING_EUR): Boolean = eur >= minEur && eur > doubtEur

    companion object {
        const val WORTH_TELLING_EUR = 0.5
    }
}
