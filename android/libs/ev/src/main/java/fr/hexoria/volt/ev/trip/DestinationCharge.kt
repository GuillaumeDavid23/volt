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
 */
data class DestinationStay(
    val charge: OnSiteCharge? = null,
    val kw: Double? = null,
    val minutes: Int? = null,
    val returnPlanned: Boolean = false,
) {
    fun encode(): String = listOf(charge?.name, kw, minutes, returnPlanned).joinToString(";") {
        it?.toString().orEmpty()
    }

    companion object {
        private const val FIELDS = 4

        fun decode(text: String?): DestinationStay? {
            val f = text?.split(';')?.takeIf { it.size == FIELDS } ?: return null
            return DestinationStay(
                OnSiteCharge.entries.firstOrNull { it.name == f[0] },
                f[1].toDoubleOrNull()?.takeIf { it > 0 },
                f[2].toIntOrNull()?.takeIf { it > 0 },
                f[3].toBoolean(),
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

    /** Share of the power on site that ends in the battery. */
    private const val AC_EFFICIENCY = 0.88
    private const val MIN_PER_H = 60.0
    private const val PERCENT = 100.0

    /**
     * @param withoutStopPercent level on arriving without any charge on the way (negative when out of reach).
     * @param wishPercent the driver's reserve on arriving, or VoltNav's; [imposed] when the driver set it: never
     * lowered then.
     * @param returnPercent energy of the way back; null when its length is not known.
     * @param toPublicPercent energy to the nearest suitable public charger; null when none is known around.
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
    )

    enum class Return {
        /** No way back to think of, or nothing known of it. */
        NONE,

        /** The energy is there, with the reserve. */
        COVERED,

        /** A public charge on the way back. */
        NEEDS_CHARGE,
    }

    /**
     * @param arrivalPercent what the plan keeps on arriving.
     * @param leavingPercent level on leaving when the charge on site can be estimated, else null.
     */
    data class Advice(val arrivalPercent: Double, val leavingPercent: Double?, val back: Return)

    /** The answer given, or a charge that cannot be counted on: « Je ne sais pas » is planned like a no. */
    @JvmStatic
    fun advise(stay: DestinationStay, t: Trip): Advice {
        val back = t.returnPercent?.takeIf { stay.returnPlanned }
        val fallback = t.toPublicPercent?.let { it + FALLBACK_MARGIN_PERCENT } ?: t.wishPercent
        val needed = back?.let { it + t.wishPercent }
        return when {
            stay.charge == OnSiteCharge.YES -> {
                val base = if (t.imposed) t.wishPercent else min(max(MIN_ARRIVAL_PERCENT, fallback), fallbackCap(t))
                withCharge(stay, t, base, needed)
            }

            stay.charge == null || needed == null -> Advice(t.wishPercent, null, Return.NONE)

            else -> withoutCharge(t, needed)
        }
    }

    /** A far public charger may ask for more than the usual reserve, within reason. */
    private fun fallbackCap(t: Trip) = max(t.wishPercent, MAX_RAISED_PERCENT / 2)

    private fun withCharge(stay: DestinationStay, t: Trip, base: Double, needed: Double?): Advice {
        val added = onSitePercent(stay, t) ?: return Advice(base, null, Return.NONE)
        fun leaving(arrival: Double) = max(arrival, min(MAX_ON_SITE_PERCENT, arrival + added))
        val arrival = max(base, t.withoutStopPercent)
        if (needed == null) return Advice(base, leaving(arrival), Return.NONE)
        if (leaving(arrival) >= needed) return Advice(base, leaving(arrival), Return.COVERED)
        // A short stay: the rest is taken on the way out if the trip charges there anyway.
        val raised = needed - added
        val worth = t.withoutStopPercent < base && raised <= MAX_RAISED_PERCENT && needed <= MAX_ON_SITE_PERCENT
        if (worth) return Advice(max(base, raised), leaving(max(base, raised)), Return.COVERED)
        return Advice(base, leaving(arrival), Return.NEEDS_CHARGE)
    }

    private fun withoutCharge(t: Trip, needed: Double): Advice {
        val wish = t.wishPercent
        if (t.withoutStopPercent >= needed) return Advice(wish, null, Return.COVERED)
        // The trip stops to charge anyway: a longer charge there spares a stop on the way back.
        if (t.withoutStopPercent < wish && needed <= MAX_RAISED_PERCENT) return Advice(needed, null, Return.COVERED)
        // Otherwise only what it takes to reach a public charger from there.
        val reach = t.toPublicPercent?.let { it + t.stationMinPercent } ?: min(needed, MAX_RAISED_PERCENT)
        return Advice(max(wish, min(reach, MAX_RAISED_PERCENT)), null, Return.NEEDS_CHARGE)
    }

    private fun onSitePercent(stay: DestinationStay, t: Trip): Double? {
        val kw = stay.kw ?: return null
        val minutes = stay.minutes ?: return null
        return min(kw, t.carAcKw) * minutes / MIN_PER_H * AC_EFFICIENCY / t.usableKwh * PERCENT
    }

    /** Whether « Pouvez-vous recharger sur place ? » would change where or how much the car charges on the way. */
    @JvmStatic
    fun worthAsking(stay: DestinationStay, t: Trip): Boolean {
        if (stay.charge != null) return false
        val yes = advise(stay.copy(charge = OnSiteCharge.YES), t).arrivalPercent
        val no = advise(stay.copy(charge = OnSiteCharge.NO), t).arrivalPercent
        return max(yes, t.withoutStopPercent) + WORTH_ASKING_PERCENT <= no
    }

    /** The same road driven back: climbs become descents. Its weather is that of the way out, the only one known. */
    @JvmStatic
    fun reversed(segments: List<RouteSegment>): List<RouteSegment> = segments.asReversed().map {
        it.copy(elevationDeltaM = -it.elevationDeltaM, headingDeg = (it.headingDeg + HALF_TURN) % FULL_TURN)
    }

    private const val HALF_TURN = 180.0
    private const val FULL_TURN = 360.0
}
