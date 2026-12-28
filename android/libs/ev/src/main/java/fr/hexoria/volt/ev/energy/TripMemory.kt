package fr.hexoria.volt.ev.energy

/** Which trip a guidance is about: the car, and the place it goes to (null when not known). */
data class TripTarget(val vehicle: String, val destination: String?)

/**
 * What a guidance showed of the consumption, kept once it stops: the energy really used, and predicted, since the
 * trip began ([InTripEstimate]), with [bands] the predicted energy by kind of road.
 */
data class TripMemory(
    val target: TripTarget,
    val atMs: Long,
    val ratio: Double,
    val observedKwh: Double,
    val predictedKwh: Double,
    val fineLevel: Boolean,
    val bands: List<Double>,
) {
    /**
     * Whether it still counts for a trip to [now] at [nowMs]: the same trip taken up again within [SAME_TRIP_MS] (a
     * charge, a meal), or another destination chosen on the way, within [SAME_DRIVE_MS]. Only a car that uses more
     * than expected counts for another destination: a frugal way to the village says nothing good of the next trip.
     */
    fun countsFor(now: TripTarget?, nowMs: Long): Boolean {
        val age = nowMs - atMs
        if (now == null || now.vehicle != target.vehicle || age < 0) return false
        val same = target.destination != null && now.destination == target.destination
        return if (same) age <= SAME_TRIP_MS else age <= SAME_DRIVE_MS && ratio > 1
    }

    fun encode(): String = listOf(
        target.vehicle,
        target.destination.orEmpty(),
        atMs,
        ratio,
        observedKwh,
        predictedKwh,
        fineLevel,
        bands.joinToString("|"),
    ).joinToString(";")

    companion object {
        const val SAME_TRIP_MS = 2 * 3_600_000L
        const val SAME_DRIVE_MS = 10 * 60_000L
        private const val FIELDS = 8

        fun decode(text: String?): TripMemory? {
            val f = text?.split(';')?.takeIf { it.size == FIELDS } ?: return null
            return runCatching {
                TripMemory(
                    TripTarget(f[0], f[1].ifEmpty { null }),
                    f[2].toLong(),
                    f[3].toDouble(),
                    f[4].toDouble(),
                    f[5].toDouble(),
                    f[6].toBooleanStrict(),
                    f[7].split('|').filter { it.isNotEmpty() }.map { it.toDouble() },
                )
            }.getOrNull()
        }
    }
}

/**
 * Keeps the [TripMemory] of the current guidance, and tells whether the last one still counts. Changing the stops
 * leaves the guidance for a moment: the consumption seen since the start was forgotten, and a car that uses more than
 * expected was announced at 16 % after 10 %.
 */
class TripMemories {
    /** The trip on screen or followed, set by the app; read when the guidance or the route changes, on that thread. */
    var target: (() -> TripTarget?)? = null

    /** Told of every new memory, for the app to survive its own death: often, a few times a minute is enough. */
    var onChange: ((TripMemory) -> Unit)? = null

    @Volatile
    var last: TripMemory? = null

    @Volatile
    private var current: TripTarget? = null

    /** The trip may be another one: the memory that counts for it, or null. */
    fun look(nowMs: Long): TripMemory? {
        current = target?.invoke()
        return counting(nowMs)
    }

    fun counting(nowMs: Long): TripMemory? = last?.takeIf { it.countsFor(current, nowMs) }

    /** The guidance now knows [trip]. */
    fun note(trip: InTripEstimate?, energy: InTripEnergy, nowMs: Long) {
        val target = current ?: return
        if (trip == null || trip.predictedKwh <= 0) return
        val memory = energy.memory(target, trip, nowMs)
        last = memory
        onChange?.invoke(memory)
    }
}
