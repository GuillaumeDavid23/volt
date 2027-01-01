package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.RouteSegment
import kotlin.math.max
import kotlin.math.min

/** « Pouvez-vous recharger sur place ? » */
enum class OnSiteCharge { YES, NO, UNKNOWN }

/**
 * What the driver said of a destination. Everything but [charge] is optional and never asked for.
 *
 * @param kw power on site; null when unknown: no level is then promised for the way back.
 * @param minutes time spent there.
 * @param returnPlanned the car drives back without a public charge being wanted.
 * @param aroundKm driven there before leaving; null when it was not said.
 */
data class DestinationStay(
    val charge: OnSiteCharge? = null,
    val kw: Double? = null,
    val minutes: Int? = null,
    val returnPlanned: Boolean = false,
    val aroundKm: Int? = null,
) {
    /** [aroundKm] only when said: what older versions wrote is read and written as it was. */
    fun encode(): String = (listOf(charge?.name, kw, minutes, returnPlanned) + listOfNotNull(aroundKm))
        .joinToString(";") { it?.toString().orEmpty() }

    /** « Faut-il prévoir le retour ? » answered about a town: no charge there is counted on. */
    fun answered(returns: Boolean): DestinationStay =
        copy(charge = OnSiteCharge.UNKNOWN, returnPlanned = returns, aroundKm = 0)

    /** The same place [ageMs] after it was said: the charger is still there, the rest was of that visit. */
    fun asOf(ageMs: Long): DestinationStay = if (ageMs in 0..VISIT_MS) this else copy(minutes = null, aroundKm = null)

    companion object {
        private const val FIELDS = 4

        /** « Des trajets sur place », when nobody says how far. VoltNav's choice, shown and changed in « Détails ». */
        const val AROUND_KM = 40

        /** Said the day before leaving, still true on the way. */
        const val VISIT_MS = 24 * 3_600_000L

        fun decode(text: String?): DestinationStay? {
            val f = text?.split(';')?.takeIf { it.size == FIELDS || it.size == FIELDS + 1 } ?: return null
            return DestinationStay(
                OnSiteCharge.entries.firstOrNull { it.name == f[0] },
                f[1].toDoubleOrNull()?.takeIf { it > 0 },
                f[2].toIntOrNull()?.takeIf { it > 0 },
                f[3].toBoolean(),
                f.getOrNull(FIELDS)?.toIntOrNull()?.takeIf { it >= 0 },
            )
        }
    }
}

/**
 * How much battery to keep on arriving, knowing what comes after: a charger on site saves a public charge before it, a
 * way back without one needs energy. Percentages of the usable battery. The way out, the site and the way back are
 * weighed together; leaving at 100 % or a station being free is never assumed.
 */
object DestinationCharge {
    /** Kept on arriving even with a charger on site, which may be taken or broken. */
    const val MIN_ARRIVAL_PERCENT = 10.0

    /** Left on reaching the nearest public charger instead of the one on site. */
    const val FALLBACK_MARGIN_PERCENT = 5.0

    /** A charge on site is not counted above this. */
    const val MAX_ON_SITE_PERCENT = 80.0

    /** Above this, arriving fuller costs more time at a fast charger than a stop on the way back. VoltNav's choice. */
    const val MAX_RAISED_PERCENT = 50.0

    /** Under this difference the answer does not change the trip: nothing is asked. */
    const val WORTH_ASKING_PERCENT = 5.0

    /** Added to a way back whose road was not worked out. */
    const val ROUGH_RETURN_PERCENT = 5.0

    /** Share of the power on site that ends in the battery. */
    private const val AC_EFFICIENCY = 0.88
    private const val MIN_PER_H = 60.0
    private const val PERCENT = 100.0

    /**
     * @param withoutStopPercent level on arriving without any charge on the way (negative when out of reach).
     * @param wishPercent the driver's reserve on arriving, or VoltNav's; [imposed] when the driver set it: a charger
     * on site then only lowers it to spare the one stop it would cost, and never when it is [strict].
     * @param returnPercent energy of the way back; null when its length is not known.
     * @param returnRough that energy comes from a straight line, not from a road.
     * @param toPublicPercent energy to the nearest suitable public charger; null when none is known around.
     * @param perKmPercent what a kilometre of the way out takes, counted for the drives there.
     */
    data class Trip(
        val withoutStopPercent: Double,
        val wishPercent: Double,
        val imposed: Boolean,
        val stationMinPercent: Double,
        val usableKwh: Double,
        val carAcKw: Double,
        val returnPercent: Double?,
        val toPublicPercent: Double?,
        val returnRough: Boolean = false,
        val strict: Boolean = false,
        val perKmPercent: Double = 0.0,
    )

    enum class Return {
        /** No way back to think of. */
        NONE,

        /** One is planned and something is missing to judge it: said, never taken as covered. */
        TO_CHECK,

        /** The energy is there, with the reserve. */
        COVERED,

        /** A public charge on the way back. */
        NEEDS_CHARGE,
    }

    /**
     * @param arrivalPercent what the plan keeps on arriving.
     * @param leavingPercent level on leaving when the charge on site can be estimated, else null.
     * @param returnNeedsPercent level on arriving that [Return.COVERED] rests on; null otherwise.
     */
    data class Advice(
        val arrivalPercent: Double,
        val leavingPercent: Double?,
        val back: Return,
        val returnNeedsPercent: Double? = null,
    )

    /** The answer given, or a charge that cannot be counted on: « Je ne sais pas » is planned like a no. */
    @JvmStatic
    fun advise(stay: DestinationStay, t: Trip): Advice {
        val back = t.returnPercent?.takeIf { stay.returnPlanned }
        val fallback = t.toPublicPercent?.let { it + FALLBACK_MARGIN_PERCENT } ?: t.wishPercent
        val around = around(stay, t)
        val needed = back?.let { needed(it, t) + around }
        return when {
            stay.charge == OnSiteCharge.YES -> {
                withCharge(stay, t, base(t, min(max(MIN_ARRIVAL_PERCENT, fallback), fallbackCap(t))), needed)
            }

            stay.charge == null -> unsure(stay, t, t.wishPercent, needed)

            // Driving there without a charger comes out of what is left on arriving, way back or not.
            needed == null -> {
                val kept = if (around > 0) max(t.wishPercent, reach(t, around) ?: around) else t.wishPercent
                unsure(stay, t, min(kept, max(t.wishPercent, MAX_RAISED_PERCENT)), null)
            }

            else -> withoutCharge(t, needed, around)
        }
    }

    /**
     * Level on arriving that spares a public charge on the way back. Null without a way back, when its length is not
     * known, or when a charger on site gives nobody knows how much.
     */
    @JvmStatic
    fun wayBackPercent(stay: DestinationStay, t: Trip): Double? {
        val back = t.returnPercent?.takeIf { stay.returnPlanned } ?: return null
        val onSite = if (stay.charge == OnSiteCharge.YES) onSitePercent(stay, t) ?: return null else 0.0
        return max(0.0, needed(back, t) + around(stay, t) - onSite)
    }

    /** Level to arrive with when the car charges on site and [enough] leaves a way out if that charger is broken. */
    private fun base(t: Trip, enough: Double): Double = when {
        t.strict -> t.wishPercent
        !t.imposed -> enough
        t.withoutStopPercent >= enough -> min(enough, t.wishPercent)
        else -> t.wishPercent
    }

    private fun needed(back: Double, t: Trip) = back + t.wishPercent + if (t.returnRough) ROUGH_RETURN_PERCENT else 0.0

    private fun around(stay: DestinationStay, t: Trip) = (stay.aroundKm ?: 0) * t.perKmPercent

    /** To drive [around] there, then reach a public charger; null when none is known. */
    private fun reach(t: Trip, around: Double) = t.toPublicPercent?.let { it + t.stationMinPercent + around }

    /** Nothing says what the site gives: the way back is covered only by what is left on arriving. */
    private fun unsure(stay: DestinationStay, t: Trip, arrival: Double, needed: Double?): Advice = when {
        !stay.returnPlanned -> Advice(arrival, null, Return.NONE)
        needed != null && t.withoutStopPercent >= needed -> Advice(arrival, null, Return.COVERED, needed)
        else -> Advice(arrival, null, Return.TO_CHECK)
    }

    /** A far public charger may ask for more than the usual reserve, within reason. */
    private fun fallbackCap(t: Trip) = max(t.wishPercent, MAX_RAISED_PERCENT / 2)

    private fun withCharge(stay: DestinationStay, t: Trip, base: Double, needed: Double?): Advice {
        val added = onSitePercent(stay, t) ?: return unsure(stay, t, base, needed)
        fun leaving(arrival: Double) = max(arrival, min(MAX_ON_SITE_PERCENT, arrival + added))
        val arrival = max(base, t.withoutStopPercent)
        if (needed == null) {
            return Advice(base, leaving(arrival), if (stay.returnPlanned) Return.TO_CHECK else Return.NONE)
        }
        val onArriving = max(0.0, needed - added)
        if (leaving(arrival) >= needed) return Advice(base, leaving(arrival), Return.COVERED, onArriving)
        // A short stay: the rest is taken on the way out if the trip charges there anyway.
        val raised = needed - added
        val worth = t.withoutStopPercent < base && raised <= MAX_RAISED_PERCENT && needed <= MAX_ON_SITE_PERCENT
        if (worth) return Advice(max(base, raised), leaving(max(base, raised)), Return.COVERED, onArriving)
        return Advice(base, leaving(arrival), Return.NEEDS_CHARGE)
    }

    private fun withoutCharge(t: Trip, needed: Double, around: Double): Advice {
        val wish = t.wishPercent
        if (t.withoutStopPercent >= needed) return Advice(wish, null, Return.COVERED, needed)
        // The trip stops to charge anyway: a longer charge there spares a stop on the way back.
        val worth = t.withoutStopPercent < wish && needed <= MAX_RAISED_PERCENT
        if (worth) return Advice(needed, null, Return.COVERED, needed)
        // Otherwise only what it takes to reach a public charger from there.
        val reach = reach(t, around) ?: min(needed, MAX_RAISED_PERCENT)
        return Advice(max(wish, min(reach, MAX_RAISED_PERCENT)), null, Return.NEEDS_CHARGE)
    }

    private fun onSitePercent(stay: DestinationStay, t: Trip): Double? {
        val kw = stay.kw ?: return null
        val minutes = stay.minutes ?: return null
        return min(kw, t.carAcKw) * minutes / MIN_PER_H * AC_EFFICIENCY / t.usableKwh * PERCENT
    }

    /**
     * Whether « Pouvez-vous recharger sur place ? » would change where or how much the car charges on the way, or make
     * an arrival a few points under the reserve all right without any stop.
     */
    @JvmStatic
    fun worthAsking(stay: DestinationStay, t: Trip): Boolean {
        if (stay.charge != null) return false
        val yes = advise(stay.copy(charge = OnSiteCharge.YES), t).arrivalPercent
        val no = advise(stay.copy(charge = OnSiteCharge.NO), t).arrivalPercent
        if (t.withoutStopPercent >= yes && t.withoutStopPercent < advise(stay, t).arrivalPercent) return true
        return max(yes, t.withoutStopPercent) + WORTH_ASKING_PERCENT <= no
    }

    /**
     * Whether what comes after a long trip is worth a question: the battery does not cover both ways, so that charging
     * there, or not, decides where the car charges, before the way back at the latest.
     */
    @JvmStatic
    fun decidesWhatFollows(stay: DestinationStay, t: Trip): Boolean = stay.charge == null &&
        (t.withoutStopPercent < (t.returnPercent ?: 0.0) + t.wishPercent || worthAsking(stay, t))

    /**
     * Whether the way back from a town, where nobody can say if the car will charge, is worth a question: the car would
     * arrive with too little for it, and nothing was said of this visit.
     */
    @JvmStatic
    fun wayBackDecides(stay: DestinationStay, t: Trip): Boolean = stay.charge != OnSiteCharge.YES &&
        stay.aroundKm == null &&
        t.withoutStopPercent < (t.returnPercent ?: 0.0) + t.wishPercent

    /** [wayBackDecides], and the answer changes how much the car charges on the way. */
    @JvmStatic
    fun wayBackWorthAsking(stay: DestinationStay, t: Trip): Boolean = wayBackDecides(stay, t) &&
        advise(stay.answered(true), t).arrivalPercent >=
        advise(stay.answered(false), t).arrivalPercent + WORTH_ASKING_PERCENT

    /** The same road driven back: climbs become descents. Its weather is that of the way out, the only one known. */
    @JvmStatic
    fun reversed(segments: List<RouteSegment>): List<RouteSegment> = segments.asReversed().map {
        it.copy(elevationDeltaM = -it.elevationDeltaM, headingDeg = (it.headingDeg + HALF_TURN) % FULL_TURN)
    }

    private const val HALF_TURN = 180.0
    private const val FULL_TURN = 360.0
}

/** Tells once when a trip whose way back was covered arrives with too little for it. Pure, one per trip. */
class ReturnWatch {
    private var shortSinceMs: Long? = null
    private var told = false

    /** @param neededPercent [DestinationCharge.Advice.returnNeedsPercent]. True the one time it is to be told. */
    fun update(atMs: Long, arrivalPercent: Double, neededPercent: Double): Boolean {
        if (arrivalPercent > neededPercent - SHORT_POINTS) {
            shortSinceMs = null
            return false
        }
        val since = shortSinceMs ?: atMs.also { shortSinceMs = it }
        if (told || atMs - since < LASTS_MS) return false
        told = true
        return true
    }

    companion object {
        /** Under this the estimate only wanders. */
        const val SHORT_POINTS = 2.0
        const val LASTS_MS = 120_000L
    }
}
