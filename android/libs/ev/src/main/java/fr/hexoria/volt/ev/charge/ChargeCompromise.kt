package fr.hexoria.volt.ev.charge

import kotlin.math.max

/**
 * One way to leave a charger: [minutes] of charge, and what it gives at the destination. Everything is an estimate.
 *
 * @param prudentPercent the arrival when the trip uses more than expected.
 * @param totalS from now to the destination: this charge, the drive and the [laterCharges].
 * @param costEur what this charge costs, null when not known (never zero for « not known »).
 */
data class DepartureChoice(
    val minutes: Int,
    val arrivalPercent: Double,
    val prudentPercent: Double,
    val laterCharges: Int,
    val totalS: Double,
    val costEur: Double? = null,
)

/** Why a longer charge is worth it. */
enum class LongerReason { AVOIDS_STOP, SAFER, MORE_RANGE }

/** « 10 more minutes and you arrive with 33 % instead of 15 % »: [choice] rather than [planned]. */
data class LongerCharge(val planned: DepartureChoice, val choice: DepartureChoice, val reason: LongerReason) {
    val minutes: Int get() = choice.minutes - planned.minutes
    val points: Double get() = choice.arrivalPercent - planned.arrivalPercent

    /** Null when either price is not known. */
    val costEur: Double? get() = choice.costEur?.let { c -> planned.costEur?.let { c - it } }
}

/**
 * The charge that is the best compromise between time and range, rather than the shortest one. Only an advice: the
 * plan keeps its own charge, no stop is ever added, and nothing is said when the shortest charge is good enough.
 */
object ChargeCompromise {
    /** The most extra time worth advising for range alone. */
    const val MAX_EXTRA_MIN = 10

    /** Arriving with this is comfortable: more is no reason to wait. */
    private const val COMFORTABLE_PERCENT = 25.0

    /** Under this in the prudent case, more charge is worth it even on a slowing charger. */
    private const val PRUDENT_PERCENT = 10.0

    /** Slower, a minute more is mostly waiting: the car has slowed down (about 30 kW on a 50 kWh battery). */
    private const val POINTS_PER_MIN = 1.0

    /** Fewer points change nothing for the driver. */
    private const val USEFUL_POINTS = 5.0

    /**
     * The longer charge to advise, null to keep the shortest.
     *
     * @param choices departures that all reach the destination, in any order; the shortest charge is the plan's.
     * @param chargeThere the driver can charge at the destination: range left on arrival is then worth no wait.
     */
    @JvmStatic
    @JvmOverloads
    fun advise(choices: List<DepartureChoice>, chargeThere: Boolean = false): LongerCharge? {
        val sorted = choices.sortedBy { it.minutes }
        val planned = sorted.firstOrNull() ?: return null
        val longer = sorted.drop(1)
        return withoutAStop(planned, longer)
            ?: safer(planned, longer, chargeThere)
            ?: if (chargeThere) null else moreRange(planned, longer)
    }

    /** A later stop less, without arriving later. */
    private fun withoutAStop(planned: DepartureChoice, longer: List<DepartureChoice>): LongerCharge? = longer
        .filter { it.laterCharges < planned.laterCharges && it.totalS <= planned.totalS }
        .minByOrNull { it.totalS }
        ?.let { LongerCharge(planned, it, LongerReason.AVOIDS_STOP) }

    /** The shortest charge that keeps a margin in the prudent case, whatever the speed of the charger. */
    private fun safer(planned: DepartureChoice, longer: List<DepartureChoice>, chargeThere: Boolean): LongerCharge? {
        if (planned.prudentPercent >= PRUDENT_PERCENT) return null
        val enough = longer.firstOrNull { it.prudentPercent >= PRUDENT_PERCENT && it.within(planned) } ?: return null
        // A charger still at full speed gives more for the time already spent there.
        val further = if (chargeThere) null else moreRange(planned, longer)?.choice
        val best = if (further != null && further.minutes > enough.minutes) further else enough
        return LongerCharge(planned, best, if (best === enough) LongerReason.SAFER else LongerReason.MORE_RANGE)
    }

    /** As far as each more minute keeps giving, up to a comfortable arrival. */
    private fun moreRange(planned: DepartureChoice, longer: List<DepartureChoice>): LongerCharge? {
        var best = planned
        for (next in longer.takeWhile { it.within(planned) }) {
            val rate = (next.arrivalPercent - best.arrivalPercent) / max(1, next.minutes - best.minutes)
            if (best.arrivalPercent >= COMFORTABLE_PERCENT || rate < POINTS_PER_MIN) break
            best = next
        }
        val advice = LongerCharge(planned, best, LongerReason.MORE_RANGE)
        return advice.takeIf { it.points >= USEFUL_POINTS }
    }

    private fun DepartureChoice.within(planned: DepartureChoice) =
        minutes - planned.minutes <= MAX_EXTRA_MIN && laterCharges <= planned.laterCharges
}
