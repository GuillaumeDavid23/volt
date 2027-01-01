package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.TelemetrySource
import java.util.Locale

/**
 * The level each vehicle of the garage was last given by hand (A7, Alpha 4 campaign: 96 % typed on the e-208, a
 * switch to the Megane and back within 30 min, and the app asked again). A typed level belongs to its vehicle: it
 * never carries over to another one, and it comes back with its vehicle while it is still valid, with its original
 * time (its age is never reset by a switch).
 *
 * When the typed level already expired because the car drove (its validity shrinks while driving), the estimate
 * carried from it is what the vehicle leaves with, kept as an estimate with its uncertainty (candidate 2: after an
 * interrupted trip, e-208 → Megane → e-208 came back with « No data »).
 *
 * Stored as one line per vehicle « id;soc;timeMs;validUntilMs », followed for an estimate by
 * « ;uncertaintyPoints[;sourceAtMs[;unseenPoints[;toConfirm[;lat;lon;atMs]]]] » (validUntil empty when not set). Pure:
 * the app keeps the text where it likes.
 */
class ManualLevels private constructor(private val levels: Map<String, Saved>) {
    /** [uncertaintyPoints] non-null marks an estimate carried from a typed level, never a typed level. */
    data class Saved(
        val socPercent: Double,
        val timestampMs: Long,
        val validUntilMs: Long?,
        val uncertaintyPoints: Double? = null,
        /** Estimates only: time of the reliable reading the estimate came from (null in older saves). */
        val sourceAtMs: Long? = null,
        /** Estimates only: [BatteryState.unseenPoints] (null in older saves). */
        val unseenPoints: Double? = null,
        /** Estimates only: [BatteryState.toConfirm]. */
        val toConfirm: Boolean = false,
        /** Estimates only: where the car was then. */
        val seen: SocEstimator.Seen? = null,
    ) {
        val estimated: Boolean get() = uncertaintyPoints != null

        /** The fields are told by their place: [unseenPoints] is written after [sourceAtMs] only. */
        internal val savesAll: Boolean get() = estimated && sourceAtMs != null

        /** This entry as the estimate it was saved from ([estimated] only). */
        fun asEstimate(): BatteryState = BatteryState(
            socPercent,
            timestampMs,
            DataOrigin.ESTIMATED,
            source = TelemetrySource.ESTIMATE,
            trust = DataTrust.ESTIMATED,
            uncertaintyPoints = uncertaintyPoints,
            sourceAtMs = sourceAtMs,
            unseenPoints = unseenPoints,
            toConfirm = toConfirm,
        )

        /** Still usable at [nowMs]: before its own validity end, else within [BatteryState.MANUAL_MAX_AGE_MS]. */
        fun validAt(nowMs: Long): Boolean =
            nowMs >= timestampMs && nowMs < (validUntilMs ?: (timestampMs + BatteryState.MANUAL_MAX_AGE_MS))
    }

    /**
     * [vehicleId] leaves with [battery] typed by hand (null: nothing to keep, any older entry is dropped). [seen] is
     * where the car is with that estimate.
     */
    fun leave(vehicleId: String, battery: BatteryState?, seen: SocEstimator.Seen? = null): ManualLevels {
        val next = levels.toMutableMap()
        if (battery == null) {
            next.remove(vehicleId)
        } else {
            val estimate = battery.origin == DataOrigin.ESTIMATED
            next[vehicleId] = Saved(
                battery.socPercent,
                battery.timestampMs,
                battery.validUntilMs.takeUnless { estimate },
                battery.uncertaintyPoints?.takeIf { estimate } ?: if (estimate) 0.0 else null,
                battery.sourceTimeMs.takeIf { estimate },
                battery.unseenPoints?.takeIf { estimate },
                battery.toConfirm,
                seen.takeIf { estimate },
            )
        }
        return ManualLevels(next)
    }

    /**
     * The active vehicle changes from [fromId], which leaves with [leaving] typed by hand, to [toId]: the levels to
     * keep, and the level [toId] comes back with (null: none, or too old).
     */
    fun switchVehicle(fromId: String?, leaving: BatteryState?, toId: String?, nowMs: Long): Pair<ManualLevels, Saved?> {
        val kept = if (fromId != null) leave(fromId, leaving) else this
        return kept to toId?.let { kept.levelOf(it, nowMs) }
    }

    /** The level [vehicleId] left with, if still valid at [nowMs]. */
    fun levelOf(vehicleId: String, nowMs: Long): Saved? = levels[vehicleId]?.takeIf { it.validAt(nowMs) }

    /**
     * The estimate [vehicleId] had when the app stopped, to carry on after a restart (S8, campaign 3: « Last known
     * battery level: 75 % (1 min) » on the resume card, then the level asked again because the estimate lived only in
     * memory). Older than a typed level lasts, it still comes back, no longer usable by itself: the driver is asked
     * about it, instead of a car without any level. Null when no estimate is kept, or when it does not come from the
     * [typed] level still usable. When it does, the typed level is shown first and the estimate takes over once it
     * expires: starting again from the typed level would forget the way driven since and count the whole time as
     * unseen (25/12/2026: no battery at all in the guidance of a resumed trip). An estimate, never a typed level.
     */
    fun estimateAfterRestart(vehicleId: String, typed: BatteryState?, nowMs: Long): BatteryState? {
        val saved = levels[vehicleId]?.takeIf { it.estimated } ?: return null
        if (nowMs - saved.timestampMs !in 0..BatteryState.ESTIMATE_MAX_AGE_MS) return null
        val another = typed != null && typed.usableAt(nowMs) && saved.sourceAtMs != typed.timestampMs
        if (another) return null
        return saved.asEstimate().copy(validUntilMs = saved.timestampMs.takeUnless { saved.validAt(nowMs) })
    }

    /** Only entries still valid at [nowMs] are written: the text never grows with old vehicles. */
    fun encode(nowMs: Long): String = levels.filterValues { it.validAt(nowMs) }.entries.joinToString("\n") { (id, s) ->
        listOf(
            id.replace(SEP, ' ').replace('\n', ' '),
            String.format(Locale.ROOT, "%.1f", s.socPercent),
            s.timestampMs.toString(),
            s.validUntilMs?.toString().orEmpty(),
        ).plus(listOfNotNull(s.uncertaintyPoints?.let { String.format(Locale.ROOT, "%.1f", it) }))
            .plus(listOfNotNull(s.sourceAtMs?.takeIf { s.estimated }?.toString()))
            .plus(listOfNotNull(s.unseenPoints?.takeIf { s.savesAll }?.let { String.format(Locale.ROOT, "%.1f", it) }))
            .plus(if (s.savesAll && s.unseenPoints != null) last(s) else emptyList())
            .joinToString(SEP.toString())
    }

    private fun last(s: Saved): List<String> = listOf(if (s.toConfirm) CONFIRM else "0") +
        s.seen?.run { listOf(degrees(at.lat), degrees(at.lon), atMs.toString()) }.orEmpty()

    private fun degrees(value: Double) = String.format(Locale.ROOT, "%.5f", value)

    /** Where the car was with the estimate kept for [vehicleId], for [SocEstimator.resume]. */
    fun seenAt(vehicleId: String): SocEstimator.Seen? = levels[vehicleId]?.seen

    companion object {
        /**
         * What a vehicle leaves with: the [typed] level while still usable at [nowMs], else the [estimate] carried
         * from it when usable, else the typed level (it is dropped once too old).
         */
        fun leaving(typed: BatteryState?, estimate: BatteryState?, nowMs: Long): BatteryState? = when {
            typed != null && typed.usableAt(nowMs) -> typed
            estimate != null && estimate.origin == DataOrigin.ESTIMATED && estimate.usableAt(nowMs) -> estimate
            else -> typed
        }

        private const val SEP = ';'
        private const val FIELDS = 4
        private const val CONFIRM = "1"
        private const val SEEN = 4

        val EMPTY = ManualLevels(emptyMap())

        private fun seen(f: List<String>): SocEstimator.Seen? {
            val lat = f.getOrNull(FIELDS + SEEN)?.toDoubleOrNull() ?: return null
            val lon = f.getOrNull(FIELDS + SEEN + 1)?.toDoubleOrNull() ?: return null
            val atMs = f.getOrNull(FIELDS + SEEN + 2)?.toLongOrNull() ?: return null
            return SocEstimator.Seen(SocEstimator.Position(lat, lon), atMs)
        }

        fun decode(text: String?): ManualLevels {
            if (text.isNullOrBlank()) return EMPTY
            val map = text.lines().mapNotNull { line ->
                val f = line.split(SEP)
                if (f.size !in FIELDS..FIELDS + SEEN + 3) return@mapNotNull null
                val soc = f[1].toDoubleOrNull() ?: return@mapNotNull null
                val time = f[2].toLongOrNull() ?: return@mapNotNull null
                val uncertainty = f.getOrNull(FIELDS)?.toDoubleOrNull()
                f[0] to Saved(
                    soc,
                    time,
                    f[3].toLongOrNull(),
                    uncertainty,
                    f.getOrNull(FIELDS + 1)?.toLongOrNull(),
                    f.getOrNull(FIELDS + 2)?.toDoubleOrNull(),
                    f.getOrNull(FIELDS + 3) == CONFIRM,
                    seen(f),
                )
            }.toMap()
            return ManualLevels(map)
        }
    }
}
