package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.TollClass

/**
 * One tolled stretch of a route, as the route matcher finds it. A closed system is priced by its entry and exit
 * stations; an open barrier or a free-flow gantry by its own id ([exitId] null).
 *
 * @param network operator network the ids belong to, for example "APRR" or "SANEF".
 */
data class TollPassage(val network: String, val entryId: String, val exitId: String? = null)

/**
 * Versioned tariff table of one network, valid from [validFromMs]. Built from a published tariff file; [source]
 * names it with its licence so the price can be checked.
 */
class TollTariffTable(
    val network: String,
    val validFromMs: Long,
    val source: String,
    private val prices: Map<Key, Map<TollClass, Double>>,
    /** Station ids of the grid, for [TollMatcher]. */
    val stations: List<String> = emptyList(),
) {
    data class Key(val entryId: String, val exitId: String?)

    /** Whether [station] is an open barrier (or the way out to an open section), priced alone. */
    fun isOpenBarrier(station: String): Boolean = prices.containsKey(Key(station, null))

    fun price(passage: TollPassage, tollClass: TollClass): Double? {
        if (passage.network != network) return null
        // No reverse lookup: some tariffs differ by direction, and a missing price must stay missing.
        return prices[Key(passage.entryId, passage.exitId)]?.get(tollClass)
    }
}

/**
 * Toll of a route. Never "free" by default: [NoToll] only when the map data says the route has no tolled road;
 * a tolled stretch without a price makes the whole estimate [Partial] or [Unknown].
 */
sealed interface TollEstimate {
    val money: Money

    data object NoToll : TollEstimate {
        override val money: Money get() = Money.of(0.0, Provenance.PROVIDER)
    }

    data class Priced(val eur: Double, val tables: List<String>) : TollEstimate {
        override val money: Money get() = Money.of(eur, Provenance.PROVIDER)
    }

    /** Some stretches priced; [knownEur] is a lower bound, never shown as the toll. */
    data class Partial(val knownEur: Double, val unpriced: List<TollPassage>) : TollEstimate {
        override val money: Money get() = Money.unknown(EnergyTariffs.TOLL_PRICE)
    }

    /** The route is tolled (or may be) and nothing is priced. */
    data class Unknown(val reason: String) : TollEstimate {
        override val money: Money get() = Money.unknown(EnergyTariffs.TOLL_PRICE)
    }
}

class TollEngine(private val tables: List<TollTariffTable>) {
    /**
     * @param tolledInMap whether the map marks any road of the route as tolled; null when the map data is missing.
     * @param passages tolled stretches the matcher recognised on the route.
     * @param tollClass the vehicle's class; null = unknown, so nothing can be priced.
     * @param nowMs only tables already valid at this time are used, the most recent first.
     */
    fun estimate(
        tolledInMap: Boolean?,
        passages: List<TollPassage>,
        tollClass: TollClass?,
        nowMs: Long,
    ): TollEstimate {
        if (tolledInMap == null) return TollEstimate.Unknown(NO_MAP_DATA)
        if (!tolledInMap && passages.isEmpty()) return TollEstimate.NoToll
        if (passages.isEmpty()) return TollEstimate.Unknown(NOT_MATCHED)
        if (tollClass == null) return TollEstimate.Unknown(NO_CLASS)

        val valid = tables.filter { it.validFromMs <= nowMs }.sortedByDescending { it.validFromMs }
        var known = 0.0
        val used = linkedSetOf<String>()
        val unpriced = mutableListOf<TollPassage>()
        for (passage in passages) {
            val hit = valid.firstNotNullOfOrNull { t -> t.price(passage, tollClass)?.let { t to it } }
            if (hit == null) {
                unpriced += passage
            } else {
                known += hit.second
                used += hit.first.source
            }
        }
        return when {
            unpriced.isEmpty() -> TollEstimate.Priced(known, used.toList())
            unpriced.size == passages.size -> TollEstimate.Unknown(NO_TARIFF)
            else -> TollEstimate.Partial(known, unpriced)
        }
    }

    /**
     * Same, from the booths [TollMatcher] recognised: a booth it could not recognise makes any priced part a lower
     * bound ([TollEstimate.Partial]), never the toll of the route.
     */
    fun estimate(tolledInMap: Boolean?, match: TollMatcher.Match, tollClass: TollClass?, nowMs: Long): TollEstimate {
        val estimate = estimate(tolledInMap, match.passages, tollClass, nowMs)
        if (match.complete) return estimate
        return when (estimate) {
            is TollEstimate.Priced -> TollEstimate.Partial(estimate.eur, emptyList())
            is TollEstimate.NoToll -> TollEstimate.Unknown(NOT_MATCHED)
            else -> estimate
        }
    }

    companion object {
        const val NO_MAP_DATA = "no map data"
        const val NOT_MATCHED = "tolled road not matched to a tariff"
        const val NO_CLASS = "vehicle toll class unknown"
        const val NO_TARIFF = "no tariff for these stretches"
    }
}
