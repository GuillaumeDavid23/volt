package fr.hexoria.volt.ev.obd

/**
 * The driver's approval of an OBD2 battery level for navigation, given in the OBD lab after comparing the value with
 * the dashboard. It is provisional and narrow: it holds only for the profile [fingerprint] (commands, bytes,
 * confidence, decoder version) and the [adapter] it was given with, and it lists each comparison made. It never turns
 * a value into [PidConfidence.VEHICLE_VALIDATED]: that needs documented readings at several battery levels.
 *
 * @param adapter Bluetooth address of the adapter used, the closest proxy VoltNav has for "this car".
 * @param comparisonsSoc battery levels at which the driver found the dashboard and OBD2 values equal.
 */
data class ObdApproval(
    val fingerprint: String,
    val adapter: String,
    val approvedAtMs: Long,
    val comparisonsSoc: List<Int>,
) {
    /** Whether this approval still covers [profile] read through [adapterAddress]. */
    fun covers(profile: ObdVehicleProfile, adapterAddress: String?): Boolean =
        fingerprint == profile.fingerprint && adapterAddress != null && adapter.equals(adapterAddress, true)

    /** Adds a comparison at [socPercent]; kept sorted, one entry per whole percent. */
    fun withComparison(socPercent: Int): ObdApproval =
        copy(comparisonsSoc = (comparisonsSoc + socPercent).distinct().sorted())

    /** Spread of the compared levels, in points: one level says little about the rest of the range. */
    val spreadPoints: Int get() = (comparisonsSoc.maxOrNull() ?: 0) - (comparisonsSoc.minOrNull() ?: 0)

    fun encode(): String =
        listOf(VERSION, fingerprint, adapter, approvedAtMs, comparisonsSoc.joinToString(",")).joinToString("|")

    companion object {
        private const val VERSION = "a1"
        private const val FIELDS = 5

        /** Approval for [profile] via [adapterAddress] at [nowMs] after one comparison at [socPercent]. */
        fun first(profile: ObdVehicleProfile, adapterAddress: String, nowMs: Long, socPercent: Int) =
            ObdApproval(profile.fingerprint, adapterAddress, nowMs, listOf(socPercent))

        /** Null for anything unreadable or written by another format version: no approval then. */
        fun decode(text: String?): ObdApproval? {
            val f = text?.split("|") ?: return null
            if (f.size != FIELDS || f[0] != VERSION) return null
            val at = f[3].toLongOrNull() ?: return null
            val socs = if (f[4].isEmpty()) emptyList() else f[4].split(",").map { it.toIntOrNull() ?: return null }
            return ObdApproval(f[1], f[2], at, socs)
        }
    }
}
