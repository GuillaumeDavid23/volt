package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Stable identity of a proposed route: the preparation request ([generation]) it was computed for and the router's
 * variant index. A result carrying another id is for another trip or another route and is dropped.
 */
data class TripOptionId(val generation: Int, val variant: Int)

/** One charging stop of a [TripOption]: the charge as last computed, and the driving time from the start to it. */
data class TripStop(val charge: ChargeStop, val driveFromStartS: Double, val driverStop: Boolean = false)

/**
 * One route proposed to the driver with its charging plan: the single model the comparison, the summary, the energy
 * line and the navigation read, so they can never disagree. Times in seconds, levels in %.
 *
 * Two stages: an estimate ([checked] false) planned on the route without stops, then, for the active route, the
 * figures of the route really built through the stops and checked leg by leg ([checked] true), which replace it.
 *
 * @param driveS driving time, detours to the chargers included.
 * @param arrivalSocPercent estimated level at the destination, null when the departure level is unknown.
 * @param energyCost energy the trip uses, priced; [Money.Unknown] when a price is missing.
 * @param toll [TollInfo.Unknown] when the map data says nothing reliable.
 * @param energy verdict against the configured reserves ([RouteValidation]): only a route [comparable] is tagged,
 *   compared or switched to automatically.
 * @param tollPrice what the tolls of a tolled route cost; null while nobody looked, never free.
 * @param mealS time eating at a stop without a charge; a meal during a charge is in that stop's time.
 */
data class TripOption(
    val id: TripOptionId,
    val active: Boolean,
    val driveS: Double,
    val distanceKm: Double,
    val stops: List<TripStop>,
    val arrivalSocPercent: Double?,
    val feasible: Boolean,
    val energyCost: Money,
    val toll: TollInfo,
    val checked: Boolean,
    val energy: EnergyStatus = if (feasible) EnergyStatus.WithinReserve else EnergyStatus.Unreachable,
    val tollPrice: TollEstimate? = null,
    val mealS: Double = 0.0,
) {
    val variant: Int get() = id.variant

    /** Energy and tolls together; unknown as soon as one of them is. */
    val totalCost: Money
        get() = energyCost + when (toll) {
            TollInfo.None -> TollEstimate.NoToll.money
            else -> (tollPrice ?: TollEstimate.fromMap(null)).money
        }

    /**
     * Keeps the configured reserves by the shown route's rules: the only routes « Fastest », the trade-offs and the
     * automatic choice may read. A route that only arrives under the reserve is shown as such, never as a saving.
     */
    val comparable: Boolean get() = feasible && energy == EnergyStatus.WithinReserve

    /** Charging time, plugging in included: always the sum of the stops. */
    val chargeS: Double get() = stops.sumOf { it.charge.chargeTimeS }

    /** Charging, and eating at a stop of its own. */
    val stoppedS: Double get() = chargeS + mealS

    /**
     * Driving plus the stops: what the trip really takes. Never a planner penalty
     * ([fr.hexoria.volt.ev.ChargePlan.penaltyS]): the arrival, the « Fastest » tag and the route comparisons read this.
     */
    val totalS: Double get() = driveS + stoppedS

    val stopCount: Int get() = stops.size

    /** Time this tolled route saves on the toll-free [free] one; null when it is not a matter of toll only. */
    internal fun savedByTollS(free: TripOption): Double? = (free.totalS - totalS)
        .takeIf { toll is TollInfo.Tolled && free.toll == TollInfo.None && free.stopCount <= stopCount }

    /** Remaining times from the start, charging included in the arrival ([TripTimes]). */
    fun times(nowMs: Long): Remaining = TripTimes.remaining(
        nowMs,
        driveS.roundToLong(),
        stops.map { it.charge.chargeTimeS.roundToLong() } + mealS.roundToLong(),
    )

    /** Wall-clock arrival at the first charging stop (charging before it included), null without stops. */
    fun nextStopArrivalMs(nowMs: Long): Long? = stops.firstOrNull()?.let {
        nowMs +
            (it.driveFromStartS * MS).roundToLong()
    }

    /** Wall-clock arrival at the destination, every charge included. */
    fun arrivalMs(nowMs: Long): Long = times(nowMs).arrivalMs

    companion object {
        private const val MS = 1000.0
        private const val S_PER_H = 3600.0

        /**
         * Estimate from a plan made on the route without stops ([segments]); driving time is the planner's (route
         * plus estimated detours). With [validation] ([RouteValidation]), the arrival is its check's and the verdict
         * its status.
         *
         * @param etaS driving time the router announces for the route without stops: longer than the speeds of the
         * [segments] on motorways and at toll plazas (docs/volt/ETA.md), as the checked figures count it. Null keeps
         * the time of the segments.
         */
        @Suppress("LongParameterList")
        fun estimate(
            id: TripOptionId,
            active: Boolean,
            plan: ChargePlan,
            segments: List<RouteSegment>,
            energyCost: Money,
            toll: TollInfo,
            isDriverStop: (ChargeStop) -> Boolean = { false },
            validation: RouteValidation.Result? = null,
            etaS: Double? = null,
        ): TripOption {
            var km = 0.0
            var s = 0.0
            val cumulative = segments.map { seg ->
                km += seg.lengthKm
                s += if (seg.speedKmh > 0) seg.lengthKm / seg.speedKmh * S_PER_H else 0.0
                km to s
            }
            val scale = if (etaS != null && s > 0) etaS / s else 1.0
            fun secondsAt(at: Double) = (cumulative.firstOrNull { it.first >= at }?.second ?: s) * scale
            var charged = 0.0
            val stops = plan.stops.map { stop ->
                val reach = secondsAt(stop.stationOnRoute.routeKm) + charged
                charged += stop.chargeTimeS
                TripStop(stop, reach, isDriverStop(stop))
            }
            return TripOption(
                id = id,
                active = active,
                driveS = plan.driveTimeS + ((etaS ?: s) - s),
                distanceKm = km,
                stops = stops,
                arrivalSocPercent = (validation?.check?.arrivalSocPercent ?: plan.arrivalSocPercent)
                    .takeIf { plan.feasible },
                feasible = plan.feasible,
                energyCost = energyCost,
                toll = toll,
                checked = false,
                energy = validation?.status
                    ?: if (plan.feasible) EnergyStatus.WithinReserve else EnergyStatus.Unreachable,
            )
        }

        /**
         * A route driven without any charge to plan (engine, or no car chosen): the router's figures are the trip's,
         * so they are [checked] at once. No level on arrival is said.
         */
        fun drive(id: TripOptionId, route: RouteVariant, energyCost: Money): TripOption = TripOption(
            id = id,
            active = route.active,
            driveS = route.facts.totalTimeS,
            distanceKm = route.facts.distanceKm,
            stops = emptyList(),
            arrivalSocPercent = null,
            feasible = true,
            energyCost = energyCost,
            toll = route.toll,
            checked = true,
        )

        /**
         * The active route as built through its stops: driving time and distance from the router ([routerDriveS],
         * [distanceKm]), each charge from the leg-by-leg [check]. Stops are the check's, in route order. [configured]
         * are the driver's reserves, the verdict's reference (the check itself may run with raised margins).
         */
        @Suppress("LongParameterList")
        fun checked(
            id: TripOptionId,
            check: PlanCheckResult,
            routerDriveS: Double,
            distanceKm: Double,
            energyCost: Money,
            toll: TollInfo,
            isDriverStop: (ChargeStop) -> Boolean = { false },
            configured: PlannerPreferences = PlannerPreferences(),
        ): TripOption {
            // The corridor's leg times scaled to the router's total, so stop arrivals add up to the summary.
            val corridorS = check.driveTimeS
            val scale = if (corridorS > 0) routerDriveS / corridorS else 1.0
            var elapsed = 0.0
            val stops = check.legs.mapNotNull { leg ->
                elapsed += leg.driveS * scale
                val stop = leg.stop ?: return@mapNotNull null
                val charge = stop.copy(
                    arrivalSocPercent = leg.socArrival,
                    departureSocPercent = leg.chargeTo ?: leg.socArrival,
                    chargeTimeS = leg.chargeTimeS,
                )
                TripStop(charge, elapsed, isDriverStop(stop)).also { elapsed += leg.chargeTimeS }
            }
            return TripOption(
                id = id,
                active = true,
                driveS = routerDriveS,
                distanceKm = distanceKm,
                stops = stops,
                arrivalSocPercent = check.arrivalSocPercent,
                feasible = check.feasible,
                energyCost = energyCost,
                toll = toll,
                checked = true,
                energy = RouteValidation.status(check, configured),
            )
        }
    }
}

/**
 * The shown route against another, from the same [TripOption]s the summary reads, charging included:
 * « 8 min gagnées » is only said when the totals differ by that much.
 *
 * @param minutesSaved positive when [TripOption] shown is faster than the other.
 * @param extraStops positive when the shown route has more stops.
 * @param energyEurMore positive when the shown route costs more energy; null when a price is unknown.
 * @param eurMore the same with the tolls in it; null when a toll is unknown too.
 */
data class TripComparison(
    val shown: TripOptionId,
    val other: TripOptionId,
    val minutesSaved: Int,
    val extraStops: Int,
    val energyEurMore: Double?,
    val toll: TollChange,
    val eurMore: Double? = null,
) {
    enum class TollChange { SAME, ADDS_TOLL, AVOIDS_TOLL, UNKNOWN }

    val timeMatters: Boolean get() = abs(minutesSaved) >= MEANINGFUL_MINUTES
    val costMatters: Boolean get() = energyEurMore != null && abs(energyEurMore) >= MEANINGFUL_EUR
    val equivalent: Boolean get() = !timeMatters && !costMatters && extraStops == 0 &&
        (toll == TollChange.SAME || toll == TollChange.UNKNOWN)

    companion object {
        const val MEANINGFUL_MINUTES = 3
        const val MEANINGFUL_EUR = 0.5
        private const val MIN_TOLLED_KM = 0.2
        private const val CENTS = 100.0
        private const val S_PER_MIN = 60.0

        fun of(shown: TripOption, other: TripOption): TripComparison = TripComparison(
            shown = shown.id,
            other = other.id,
            minutesSaved = ((other.totalS - shown.totalS) / S_PER_MIN).roundToInt(),
            extraStops = shown.stopCount - other.stopCount,
            energyEurMore = more(shown.energyCost, other.energyCost),
            toll = tollChange(tolled(shown.toll), tolled(other.toll)),
            eurMore = more(shown.totalCost, other.totalCost),
        )

        private fun more(a: Money, b: Money): Double? =
            if (a is Money.Known && b is Money.Known) ((a.eur - b.eur) * CENTS).roundToInt() / CENTS else null

        private fun tolled(t: TollInfo): Boolean? = when (t) {
            TollInfo.None -> false
            TollInfo.Unknown -> null
            is TollInfo.Tolled -> t.tolledKm > MIN_TOLLED_KM
        }

        private fun tollChange(a: Boolean?, b: Boolean?): TollChange = when {
            a == null || b == null -> TollChange.UNKNOWN
            a == b -> TollChange.SAME
            a -> TollChange.ADDS_TOLL
            else -> TollChange.AVOIDS_TOLL
        }
    }
}

/**
 * What paying the toll brings: [minutesSaved] on the toll-free route for [eurMore], energy included on both sides.
 * [eurMore] can be negative: the toll-free route then costs more energy than the toll it saves.
 */
data class TollTrade(val minutesSaved: Int, val eurMore: Double) {
    /** Null when the toll route saves no time, or no money is paid for it. */
    val eurPerMinute: Double? get() = if (minutesSaved > 0 && eurMore > 0) eurMore / minutesSaved else null

    companion object {
        /** Null unless every price is known, [tolled] is tolled and [free] is not. */
        fun of(tolled: TripOption, free: TripOption): TollTrade? {
            if (tolled.toll !is TollInfo.Tolled || free.toll != TollInfo.None) return null
            val c = TripComparison.of(tolled, free)
            return c.eurMore?.let { TollTrade(c.minutesSaved, it) }
        }
    }
}

/**
 * The routes proposed for the current preparation request. Results are tagged with their [TripOptionId]: one for an
 * older generation is dropped, and a planner estimate never overwrites the checked figures of the same route.
 *
 * Checked figures outlive the request within one trip context (same trip, level and vehicle, another chosen route):
 * a route that was built and checked keeps its real figures on its card instead of the planner's estimate (Amiens
 * 30 %, candidate 2: the « 1 h 02 without charge » card was an estimate the real route did not keep, 1 h 06 with a
 * charge once built).
 *
 * @param mealS time the driver eats at a stop without a charge, whatever the route ([TripOption.mealS]).
 */
class TripOptions(internal val mealS: () -> Double = { 0.0 }) {
    var generation: Int = 0
        private set

    var all: List<TripOption> = emptyList()
        private set

    private var context: Any? = null

    /** Checked figures of the routes built in this context, by variant. */
    private val tried = HashMap<Int, TripOption>()

    /** Routes the driver chose that the preparation could not validate once built, in this context. */
    private val notKept = HashSet<Int>()

    /**
     * A new request: everything before it is obsolete, except the checked figures of the same [context] (null: none
     * kept).
     */
    fun reset(generation: Int, context: Any? = null) {
        this.generation = generation
        if (context == null || context != this.context) {
            tried.clear()
            notKept.clear()
        }
        this.context = context
        all = emptyList()
    }

    /** Planner estimates of every route; false (and nothing changes) for another generation. */
    fun offer(options: List<TripOption>): Boolean {
        if (options.any { it.id.generation != generation }) return false
        val checked = all.filter { it.checked && it.id.generation == generation }
        val activeChecked = checked.firstOrNull { it.active }
        all = options.map { o ->
            checked.firstOrNull { it.id == o.id }
                ?: tried[o.variant]?.takeIf { o.id != activeChecked?.id && !o.active }?.copy(id = o.id, active = false)
                ?: o
        }.map { if (it.variant in notKept && !it.active) it.copy(energy = EnergyStatus.NotKept) else it }
            .ifEmpty { checked }
        oneActive()
        return true
    }

    /** Figures of the active route built through its stops; false (and nothing changes) for another generation. */
    fun settle(option: TripOption): Boolean {
        if (option.id.generation != generation || !option.checked) return false
        val others = all.filterNot { it.id == option.id }.map { it.copy(active = false) }
        all = (others + option).sortedBy { it.variant }
        tried[option.variant] = option
        notKept -= option.variant
        return true
    }

    /**
     * The route [variant] the driver chose could not be validated once built ([RouteChoice]): its card says so in
     * this context and it is never chosen automatically.
     */
    fun notKept(variant: Int) {
        notKept += variant
        all = all.map { if (it.variant == variant && !it.active) it.copy(energy = EnergyStatus.NotKept) else it }
    }

    /** Only one route is shown: the checked one when there is one (a late estimate brings the router's old flag). */
    private fun oneActive() {
        val shown = all.firstOrNull { it.active && it.checked } ?: all.firstOrNull { it.active } ?: return
        all = all.map { if (it.active && it.id != shown.id) it.copy(active = false) else it }
    }

    val active: TripOption? get() = all.firstOrNull { it.active }

    /**
     * Another route of this request that clearly beats the shown one once charging is counted (Amiens 30 %: shown
     * 1 h 04 with a 7-min charge and 1,78 €, other 1 h 02 without charge and 1,11 €): not slower in total, no more
     * stops, not dearer, no toll added, and better by one stop, [TripComparison.MEANINGFUL_MINUTES] or
     * [TripComparison.MEANINGFUL_EUR]. Null while the shown route is not checked, or when none qualifies. The router
     * picks its default on driving time alone; the app shows this one instead, unless the driver chose a route.
     * A tolled route also gives way to a toll-free one it hardly beats ([tollBringsNothing]): paying must be worth it.
     * A route whose figures are checked (built earlier in this context) is preferred to an estimate of equal total.
     */
    fun preferred(): TripOption? {
        val shown = active?.takeIf { it.checked && it.feasible } ?: return null
        return all.filter { it.id != shown.id && it.comparable && it.id.generation == generation }
            .filter { beats(it, shown) }
            .minWithOrNull(
                compareBy<TripOption> { it.totalS }.thenBy { it.stopCount }.thenBy { !it.checked },
            )
    }
    private fun beats(other: TripOption, shown: TripOption): Boolean {
        if (tollBringsNothing(shown, other)) return true
        val c = TripComparison.of(shown, other)
        val dearer = c.energyEurMore?.let { it < 0 } ?: false
        val addsToll = c.toll == TripComparison.TollChange.AVOIDS_TOLL
        // Shown faster, other with more stops, other dearer, or the other adds a toll: not clearly better.
        val worse = c.minutesSaved > 0 || c.extraStops < 0
        if (worse || dearer || addsToll) return false
        return c.extraStops > 0 || -c.minutesSaved >= TripComparison.MEANINGFUL_MINUTES || c.costMatters
    }

    /** The tolled [shown] route hardly beats the toll-free one, charging included. */
    private fun tollBringsNothing(shown: TripOption, free: TripOption): Boolean {
        val savedS = shown.savedByTollS(free) ?: return false
        return savedS < MIN_TOLL_GAIN_S || savedS < MIN_TOLL_GAIN_RATIO * free.totalS
    }

    /** The shown route against each other one, fastest other first; empty while the shown route is not checked. */
    fun comparisons(): List<TripComparison> {
        val shown = active?.takeIf { it.checked } ?: return emptyList()
        return all.filter {
            it.id != shown.id && it.comparable
        }.sortedBy { it.totalS }.map { TripComparison.of(shown, it) }
    }

    private companion object {
        /** The engine's own rule (libs/routing/volt_route_choice.hpp, ChoiceParams), here with charging counted. */
        const val MIN_TOLL_GAIN_S = 5 * 60.0
        const val MIN_TOLL_GAIN_RATIO = 0.05
    }
}
