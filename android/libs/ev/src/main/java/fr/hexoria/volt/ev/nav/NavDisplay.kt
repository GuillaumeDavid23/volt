package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.ui.EnergyStrip
import kotlin.math.roundToInt

/**
 * Alpha 4.5 (A3 hybride): what the guidance panel shows about energy, from figures already computed by
 * [NavTripSummary] and the battery reading. Nothing here estimates anything: it only chooses and words.
 */
object NavDisplay {
    /** How the energy part of the panel is laid out. */
    enum class EnergyLayout {
        /** No battery reading and no destination figure: nothing is shown, never a guess. */
        NONE,

        /** Direct trip (no charging stop ahead): one line, battery now and at arrival, no strip. */
        SIMPLE,

        /** Charging stops ahead: strip plus now / next charging stop / arrival. */
        TRIO,
    }

    /**
     * @param hasNow a fresh battery reading is available.
     * @param hasDest a destination figure (estimate, plan or shortfall) is available.
     */
    @JvmStatic
    fun layout(summary: NavTripSummary?, hasNow: Boolean, hasDest: Boolean): EnergyLayout = when {
        summary != null && summary.stopsAhead > 0 && summary.next != null -> EnergyLayout.TRIO
        hasNow || hasDest -> EnergyLayout.SIMPLE
        else -> EnergyLayout.NONE
    }

    /**
     * The strip of the part still to drive: the car at the start, the charging stops ahead, the destination at the
     * end. Null on a direct trip, or when the position of a stop is unknown (a stop would be missing from the line).
     */
    @JvmStatic
    fun strip(summary: NavTripSummary?): EnergyStrip? {
        val s = summary ?: return null
        val total = s.remainingKm ?: return null
        val kms = s.aheadKms
        if (s.stopsAhead == 0 || kms.size != s.stopsAhead || kms.any { it == null }) return null
        return EnergyStrip.of(total, kms.filterNotNull(), travelledKm = 0.0)
    }

    /** Words of the step line, supplied by the platform (Android resources). */
    interface StepLabels {
        val unnamed: String

        fun km(km: Int): String

        /** Planned battery level on arrival at the stop: a plan figure, worded as such. */
        fun plannedSoc(percent: Int): String

        fun arrival(epochMs: Long): String

        fun charge(seconds: Long): String
    }

    /**
     * The next charging stop as one line, in the same order everywhere (panel, notification, Android Auto):
     * name, distance, planned level, then with [full] the arrival time and the charging time. Unknown parts are left
     * out.
     */
    @JvmStatic
    fun stepParts(next: NextStop, labels: StepLabels, full: Boolean): List<String> = listOfNotNull(
        next.name?.trim()?.takeIf { it.isNotEmpty() } ?: labels.unnamed,
        next.km?.takeIf { it.isFinite() && it >= 0 }?.let { labels.km(it.roundToInt()) },
        next.plannedArrivalSocPercent?.takeIf { it.isFinite() }?.let {
            labels.plannedSoc(it.roundToInt().coerceIn(0, MAX_PERCENT))
        },
        next.arrivalMs?.takeIf { full }?.let { labels.arrival(it) },
        next.chargeSeconds?.takeIf { full && it > 0 }?.let { labels.charge(it) },
    )

    @JvmStatic
    fun stepLine(next: NextStop, labels: StepLabels, full: Boolean): String =
        stepParts(next, labels, full).joinToString(SEPARATOR)

    /** Details after the name, for layouts that show the name on its own line. Null when there are none. */
    @JvmStatic
    fun stepDetail(next: NextStop, labels: StepLabels, full: Boolean): String? =
        stepParts(next, labels, full).drop(1).joinToString(SEPARATOR).ifEmpty { null }

    /**
     * [name] cut to [max] characters with « … », at a word boundary when one is close enough, so a long destination
     * leaves room for what follows it (« à … · arrivée »). Blank names give null.
     */
    @JvmStatic
    fun shorten(name: String?, max: Int): String? {
        val text = name?.trim()?.replace(SPACES, " ")?.takeIf { it.isNotEmpty() } ?: return null
        if (max < 2 || text.length <= max) return text
        val cut = text.substring(0, max - 1)
        val space = cut.lastIndexOf(' ')
        // A cut that ends a word keeps it; otherwise back to the last space when it keeps at least half the room.
        val head = if (text[max - 1] != ' ' && space >= max / 2) cut.substring(0, space) else cut
        return head.trimEnd(' ', ',', '-', '·', '.') + ELLIPSIS
    }

    const val SEPARATOR = " · "
    const val ELLIPSIS = "…"

    /** Destination names longer than this are shortened in the arrival cell and the notification. */
    const val DEST_MAX_CHARS = 22

    private const val MAX_PERCENT = 100
    private val SPACES = Regex("\\s+")
}
