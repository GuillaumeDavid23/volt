package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance

/**
 * Toll of a route. Never "free" by default: [NoToll] only when the map data says the route has no tolled road;
 * a tolled stretch without a price makes the whole estimate [Partial] or [Unknown].
 */
sealed interface TollEstimate {
    val money: Money

    data object NoToll : TollEstimate {
        override val money: Money get() = Money.of(0.0, Provenance.PROVIDER)
    }

    /**
     * @param sources published grids the prices come from, each with the day it applies from.
     * @param variesWithHour the operator raises or lowers this toll at some hours the car may be there: the normal
     *   price is given.
     */
    data class Priced(val eur: Double, val sources: List<String>, val variesWithHour: Boolean = false) : TollEstimate {
        override val money: Money get() = Money.of(eur, Provenance.PROVIDER)
    }

    /** Some stretches priced; [knownEur] is a lower bound, never shown as the toll. [unpriced]: station names. */
    data class Partial(val knownEur: Double, val unpriced: List<String>) : TollEstimate {
        override val money: Money get() = Money.unknown(EnergyTariffs.TOLL_PRICE)
    }

    /** The route is tolled (or may be) and nothing is priced. */
    data class Unknown(val reason: String) : TollEstimate {
        override val money: Money get() = Money.unknown(EnergyTariffs.TOLL_PRICE)
    }

    companion object {
        const val NO_MAP_DATA = "no map data"
        const val NOT_MATCHED = "tolled road not matched to a tariff"
        const val NO_CLASS = "vehicle toll class unknown"
        const val NO_TARIFF = "no tariff for these stretches"

        /** What the map alone tells: no toll, or a toll nobody priced yet. Null [tolled]: no map data. */
        fun fromMap(tolled: Boolean?): TollEstimate = when (tolled) {
            null -> Unknown(NO_MAP_DATA)
            false -> NoToll
            true -> Unknown(NOT_MATCHED)
        }
    }
}
