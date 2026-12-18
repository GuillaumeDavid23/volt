package fr.hexoria.volt.ev.trip

/**
 * The chargers the driver chose for one destination: pinned with « Remplacer », taken off with « Retirer » or
 * replaced, and those left out by VoltNav itself (long road detour, clash with a route point). They belong to the
 * destination, not to a route: a replan from the current position, another level or a retry keeps them (campaign 5,
 * N3), and they are written to disk at each change so a process death in planning keeps them too ([encode]), like
 * the trip snapshot does once the guidance started. A pinned charger is dropped only once it is no longer ahead
 * ([dropPinnedNotAhead]: passed, or off the new route), with the reason told to the caller.
 */
class DriverChoices {
    /** The destination these choices are for ([TripKey.place]), null before any trip. */
    var destination: String? = null
        private set

    private val pinnedIds = LinkedHashSet<String>()
    private val excludedIds = LinkedHashSet<String>()

    val pinned: Set<String> get() = pinnedIds
    val excluded: Set<String> get() = excludedIds

    /**
     * The trip's destination is [key]: the same one keeps everything; another one starts from [saved] (choices kept
     * on disk, [encode]) when they are for [key] and not older than [MAX_AGE_MS], else from nothing. True when the
     * destination changed.
     */
    fun forDestination(key: String?, saved: String?, nowMs: Long): Boolean {
        if (key == destination) return false
        pinnedIds.clear()
        excludedIds.clear()
        destination = key
        val back = saved?.let { decode(it) }?.takeIf { it.destination == key && nowMs - it.savedAtMs in 0..MAX_AGE_MS }
        back?.let {
            pinnedIds += it.pinned
            excludedIds += it.excluded
        }
        return true
    }

    /** The choices of a resumed trip ([TripSnapshot.pinnedIds], [TripSnapshot.excludedIds]) for [key]. */
    fun restore(key: String, pinned: List<String>, excluded: List<String>) {
        destination = key
        pinnedIds.clear()
        excludedIds.clear()
        excludedIds += excluded
        pinnedIds += pinned.filterNot { it in excludedIds }
    }

    /** « Remplacer »: [oldId] is never proposed again, [newId] is kept by every later plan. */
    fun replaced(oldId: String, newId: String) {
        excludedIds += oldId
        pinnedIds -= oldId
        excludedIds -= newId
        pinnedIds += newId
    }

    /** A replacement that left no feasible trip: the replaced charger comes back, the new one is no longer pinned. */
    fun revert(oldId: String, newId: String) {
        excludedIds -= oldId
        pinnedIds -= newId
    }

    /** « Retirer », or VoltNav leaving a charger out: never proposed again for this destination. */
    fun exclude(id: String) {
        excludedIds += id
        pinnedIds -= id
    }

    /**
     * The pinned chargers not among [aheadIds] (the chargers along the route from where the car is) are dropped:
     * passed, or no longer on the route. Returns them, for the log.
     */
    fun dropPinnedNotAhead(aheadIds: Set<String>): List<String> {
        val gone = pinnedIds.filterNot { it in aheadIds }
        pinnedIds -= gone.toSet()
        return gone
    }

    fun clear() {
        destination = null
        pinnedIds.clear()
        excludedIds.clear()
    }

    /** One line « destination|savedAt|pinned,…|excluded,… », null when there is nothing to keep. */
    fun encode(nowMs: Long): String? {
        val key = destination ?: return null
        if (pinnedIds.isEmpty() && excludedIds.isEmpty()) return null
        return listOf(key, nowMs.toString(), pinnedIds.joinToString(","), excludedIds.joinToString(","))
            .joinToString("|")
    }

    private class Saved(
        val destination: String,
        val savedAtMs: Long,
        val pinned: List<String>,
        val excluded: List<String>,
    )

    companion object {
        /** As long as an interrupted trip is offered again ([ResumePolicy.MAX_AGE_MS]). */
        const val MAX_AGE_MS = ResumePolicy.MAX_AGE_MS

        private const val FIELDS = 4

        private fun decode(line: String): Saved? {
            val f = line.trim().split('|')
            if (f.size != FIELDS) return null
            val time = f[1].toLongOrNull() ?: return null
            fun ids(s: String) = s.split(',').filter { it.isNotBlank() }
            return Saved(f[0], time, ids(f[2]), ids(f[3]))
        }
    }
}
