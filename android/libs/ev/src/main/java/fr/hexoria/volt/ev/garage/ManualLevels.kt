package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.BatteryState
import java.util.Locale

/**
 * The level each vehicle of the garage was last given by hand (A7, Alpha 4 campaign: 96 % typed on the e-208, a
 * switch to the Megane and back within 30 min, and the app asked again). A typed level belongs to its vehicle: it
 * never carries over to another one, and it comes back with its vehicle while it is still valid, with its original
 * time (its age is never reset by a switch).
 *
 * Stored as one line per vehicle « id;soc;timeMs;validUntilMs » (validUntil empty when not set). Pure: the app keeps
 * the text where it likes.
 */
class ManualLevels private constructor(private val levels: Map<String, Saved>) {
    data class Saved(val socPercent: Double, val timestampMs: Long, val validUntilMs: Long?) {
        /** Still usable at [nowMs]: before its own validity end, else within [BatteryState.MANUAL_MAX_AGE_MS]. */
        fun validAt(nowMs: Long): Boolean =
            nowMs >= timestampMs && nowMs < (validUntilMs ?: (timestampMs + BatteryState.MANUAL_MAX_AGE_MS))
    }

    /** [vehicleId] leaves with [battery] typed by hand (null: nothing to keep, any older entry is dropped). */
    fun leave(vehicleId: String, battery: BatteryState?): ManualLevels {
        val next = levels.toMutableMap()
        if (battery == null) {
            next.remove(vehicleId)
        } else {
            next[vehicleId] = Saved(battery.socPercent, battery.timestampMs, battery.validUntilMs)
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

    /** Only entries still valid at [nowMs] are written: the text never grows with old vehicles. */
    fun encode(nowMs: Long): String = levels.filterValues { it.validAt(nowMs) }.entries.joinToString("\n") { (id, s) ->
        listOf(
            id.replace(SEP, ' ').replace('\n', ' '),
            String.format(Locale.ROOT, "%.1f", s.socPercent),
            s.timestampMs.toString(),
            s.validUntilMs?.toString().orEmpty(),
        ).joinToString(SEP.toString())
    }

    companion object {
        private const val SEP = ';'
        private const val FIELDS = 4

        val EMPTY = ManualLevels(emptyMap())

        fun decode(text: String?): ManualLevels {
            if (text.isNullOrBlank()) return EMPTY
            val map = text.lines().mapNotNull { line ->
                val f = line.split(SEP)
                if (f.size != FIELDS) return@mapNotNull null
                val soc = f[1].toDoubleOrNull() ?: return@mapNotNull null
                val time = f[2].toLongOrNull() ?: return@mapNotNull null
                f[0] to Saved(soc, time, f[3].toLongOrNull())
            }.toMap()
            return ManualLevels(map)
        }
    }
}
